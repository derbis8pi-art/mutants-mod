package dev.mutants;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.ForgeEventFactory;

import java.util.ArrayList;
import java.util.List;

/** Plans the cheapest route to the enemy with {@link SurfacePlanner} and moves the mutant along it. */
final class PathFollower {
    private static final double WALK_SPEED = 0.28D;  // about a sprinting player
    private static final double CLIMB_SPEED = 0.2D;
    private static final double CRAWL_SPEED = 0.14D;
    private static final int BUDGET = 5000;          // cells looked at per planning
    private static final int PLANS_PER_TICK = 3;     // for all mutants together, so that crowds do not lag

    private static long planTick;
    private static int plans;

    private final MutantEntity mutant;
    private final List<SurfacePlanner.Step> steps = new ArrayList<>();
    private int index;
    private int wait;
    private int age;
    private int stuck;
    private double lastLeft;
    private BlockPos plannedFor;
    private BlockPos breaking;
    private int breakTicks;
    private boolean running;   // straight at the enemy, no route and no penalties
    private int noRunning;     // ticks during which the straight line is not trusted
    private Vec3 lastRun;      // where it was a tick ago while running
    private int standing;
    private boolean direct;    // the straight line is in use
    private boolean clearWay;  // last answer of the straight line check
    private int checkedAt = -100;
    private int checkedTarget;
    private SurfacePlanner.Step from; // where the current route was planned from

    PathFollower(MutantEntity mutant) {
        this.mutant = mutant;
    }

    private Level level() {
        return mutant.level();
    }

    /* ---------- what the planner sees ---------- */

    private int flags(BlockPos pos) {
        if (!level().isLoaded(pos)) return SurfacePlanner.SOLID;
        BlockState state = level().getBlockState(pos);
        FluidState fluid = state.getFluidState();
        int flags = 0;
        if (fluid.is(FluidTags.WATER)) flags |= SurfacePlanner.WATER;
        if (fluid.is(FluidTags.LAVA) || state.is(BlockTags.FIRE) || state.is(Blocks.CACTUS)) flags |= SurfacePlanner.DANGER;
        VoxelShape shape = state.getCollisionShape(level(), pos);
        boolean openDoor = state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.OPEN);
        if (!shape.isEmpty() && shape.max(Direction.Axis.Y) > 0.5D && !openDoor && !state.is(BlockTags.CLIMBABLE)) {
            flags |= SurfacePlanner.SOLID;
            if (shape.max(Direction.Axis.Y) > 1.0D) flags |= SurfacePlanner.TALL;
            if (state.is(MutantEntity.BREAKABLE)) flags |= SurfacePlanner.BREAKABLE;
        }
        return flags;
    }

    /** Where the feet go inside a cell: on top of a slab or a carpet if there is one. */
    private Vec3 spot(SurfacePlanner.Step step) {
        BlockPos pos = new BlockPos(step.x, step.y, step.z);
        VoxelShape shape = level().getBlockState(pos).getCollisionShape(level(), pos);
        double up = 0.0D;
        if (!shape.isEmpty() && shape.max(Direction.Axis.Y) <= 0.5D) up = shape.max(Direction.Axis.Y);
        return new Vec3(step.x + 0.5D, step.y + up, step.z + 0.5D);
    }

    private SurfacePlanner planner(boolean mayBreak) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        return new SurfacePlanner((x, y, z) -> flags(at.set(x, y, z)), mayBreak);
    }

    /* ---------- running straight ---------- */

    private boolean canRun(LivingEntity target) {
        if (noRunning > 0 || mutant.isInWater()) return false;
        if (!mutant.onGround()) return running; // finish a hop or a small drop first
        // looked at a few times a second, not every tick
        if (mutant.tickCount - checkedAt >= 4 || checkedTarget != target.getId()) {
            checkedAt = mutant.tickCount;
            checkedTarget = target.getId();
            clearWay = planner(false).straight(mutant.getX(), mutant.getY(), mutant.getZ(),
                    target.getX(), target.getY(), target.getZ(), false);
        }
        return clearWay;
    }

    private void run(LivingEntity target) {
        if (!running) {
            stop(); // forget the route
            running = true;
            lastRun = null;
            standing = 0;
        }
        if (mutant.isCrawling()) mutant.standUp();
        mutant.setMaxUpStep(1.05F); // single blocks of a hill are stepped up without stopping
        Vec3 way = new Vec3(target.getX() - mutant.getX(), 0.0D, target.getZ() - mutant.getZ());
        double length = way.length();
        if (length > 0.05D) {
            Vec3 move = way.scale(Math.min(length, WALK_SPEED) / length);
            mutant.setDeltaMovement(move.x, mutant.getDeltaMovement().y, move.z);
            face(way);
        }
        // not moving although it should: something is in the way that the check missed
        boolean still = lastRun != null && mutant.position().distanceToSqr(lastRun) < 0.0025D;
        lastRun = mutant.position();
        standing = still && length > 0.5D ? standing + 1 : 0;
        if (standing > 20) {
            stop();
            noRunning = 100;
        }
    }

    /** On a flat part of a route, skip the zigzag and head straight for the furthest point in sight. */
    private void cutCorners() {
        SurfacePlanner.Step here = steps.get(index);
        if (!mutant.onGround() && !mutant.isNoGravity() || here.cling || here.crawl || here.drop) return;
        if (Math.abs(mutant.getY() - here.y) > 0.1D) return;
        SurfacePlanner planner = planner(false);
        int best = index;
        for (int i = index + 1; i < steps.size() && i <= index + 12; i++) {
            SurfacePlanner.Step next = steps.get(i);
            if (next.cling || next.crawl || next.drop || next.y != here.y) break;
            if (planner.straight(mutant.getX(), mutant.getY(), mutant.getZ(),
                    next.x + 0.5D, next.y, next.z + 0.5D, true)) best = i;
        }
        if (best != index) {
            index = best;
            lastLeft = Double.MAX_VALUE;
            stuck = 0;
        }
    }

    /* ---------- following ---------- */

    void stop() {
        running = false;
        direct = false;
        mutant.setMaxUpStep(0.6F);
        steps.clear();
        index = 0;
        plannedFor = null;
        stopBreaking();
        mutant.setNoGravity(false);
        mutant.setClimbing(false);
    }

    boolean isActive() {
        return index < steps.size();
    }

    /* ---------- showing the way to add-ons ---------- */

    /**
     * Empty when there is nothing to show. "mode" 1: straight at entity "target".
     * "mode" 2: a route; "points" holds four numbers per point: x, y, z in half blocks and the side the
     * square faces (Direction id, plus 8 when crawling), "done" points are behind, "goal" is point B.
     */
    CompoundTag describe(LivingEntity target) {
        CompoundTag tag = new CompoundTag();
        if (target == null) return tag;
        if (direct) {
            tag.putByte("mode", (byte) 1);
            tag.putInt("target", target.getId());
        } else if (isActive() && plannedFor != null) {
            tag.putByte("mode", (byte) 2);
            int[] points = new int[(steps.size() + 1) * 4];
            contact(from, points, 0);
            for (int i = 0; i < steps.size(); i++) contact(steps.get(i), points, (i + 1) * 4);
            tag.putIntArray("points", points);
            tag.putInt("done", index);
            tag.putIntArray("goal", new int[] {plannedFor.getX(), plannedFor.getY(), plannedFor.getZ()});
        }
        return tag;
    }

    /** The face of a block the mutant stands on or holds on to in this cell. */
    private void contact(SurfacePlanner.Step step, int[] out, int at) {
        BlockPos cell = new BlockPos(step.x, step.y, step.z);
        int x = step.x * 2 + 1, y = step.y * 2, z = step.z * 2 + 1;
        Direction facing = Direction.UP;
        if ((flags(cell.below()) & SurfacePlanner.SOLID) == 0) {
            int height = step.crawl ? 1 : 2;
            Direction wall = null;
            int level = 0;
            for (int h = 0; h < height && wall == null; h++) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if ((flags(cell.above(h).relative(side)) & SurfacePlanner.SOLID) != 0) {
                        wall = side;
                        level = h;
                        break;
                    }
                }
            }
            if (wall != null) {
                facing = wall.getOpposite();
                x += wall.getStepX();
                y += level * 2 + 1;
                z += wall.getStepZ();
            } else if ((flags(cell.above(height)) & SurfacePlanner.SOLID) != 0) {
                facing = Direction.DOWN;
                y += height * 2;
            } // otherwise it holds on to an edge: a level square in the cell
        } else {
            y += (int) Math.round((spot(step).y - step.y) * 2.0D);
        }
        out[at] = x;
        out[at + 1] = y;
        out[at + 2] = z;
        out[at + 3] = facing.get3DDataValue() + (step.crawl ? 8 : 0);
    }

    /** Called every tick while there is an enemy to chase. */
    void tick(LivingEntity target) {
        if (wait > 0) wait--;
        if (noRunning > 0) noRunning--;
        age++;
        BlockPos goal = BlockPos.containing(target.getX(), target.getY() + 0.2D, target.getZ());

        boolean inReach = mutant.distanceTo(target) < mutant.reach(target) * 0.8D && mutant.hasLineOfSight(target);

        // the way is clear: just run at the enemy, the route and its penalties are not needed
        if (canRun(target)) {
            if (inReach) hold();
            else run(target);
            direct = true;
            return;
        }
        direct = false;
        if (running) {
            stop(); // the straight line is gone: plan a route at once
            wait = 0;
        }

        boolean falling = isActive() && steps.get(index).drop && !mutant.onGround();
        boolean moved = plannedFor != null && plannedFor.distManhattan(goal) >= 2;
        if (!falling && wait == 0 && (!isActive() || moved || age > 60) && myTurn()) plan(goal);

        if (inReach) {
            hold(); // close enough to hit
            return;
        }
        if (!isActive()) {
            mutant.setNoGravity(false);
            mutant.setClimbing(false);
            return;
        }
        advance();
    }

    private boolean myTurn() {
        long now = level().getGameTime();
        if (now != planTick) {
            planTick = now;
            plans = 0;
        }
        return plans++ < PLANS_PER_TICK;
    }

    private void plan(BlockPos goal) {
        boolean mayBreak = ForgeEventFactory.getMobGriefingEvent(level(), mutant);
        SurfacePlanner planner = planner(mayBreak);
        BlockPos start = BlockPos.containing(mutant.getX(), mutant.getY() + 0.2D, mutant.getZ());
        SurfacePlanner.Route route = planner.find(start.getX(), start.getY(), start.getZ(),
                goal.getX(), goal.getY(), goal.getZ(), BUDGET);

        steps.clear();
        index = 0;
        stuck = 0;
        lastLeft = Double.MAX_VALUE;
        age = 0;
        plannedFor = goal;
        // spread the work when there are many mutants
        wait = 10 + mutant.getRandom().nextInt(10);
        if (route == null || route.steps.isEmpty()) return;
        from = new SurfacePlanner.Step(start.getX(), start.getY(), start.getZ(), mutant.isCrawling(), mutant.isClimbing(), false);

        SurfacePlanner.Step first = route.steps.get(0);
        if (first.y != start.getY() || first.crawl) {
            // line up with the middle of the block before going up, down or into a gap
            steps.add(new SurfacePlanner.Step(start.getX(), start.getY(), start.getZ(), mutant.isCrawling(), mutant.isClimbing(), false));
        }
        steps.addAll(route.steps);
        // a finished path may be followed by the next one at once
        if (!route.complete) wait = 0;
    }

    /** Stay where you are (and do not slide off the wall). */
    void hold() {
        boolean onWall = isActive() && steps.get(index).cling && !steps.get(index).drop;
        mutant.setNoGravity(onWall || mutant.isClimbing() && !mutant.onGround());
        Vec3 motion = mutant.getDeltaMovement();
        mutant.setDeltaMovement(0.0D, mutant.isNoGravity() ? 0.0D : motion.y, 0.0D);
        mutant.fallDistance = 0.0F;
    }

    private void advance() {
        cutCorners();
        SurfacePlanner.Step step = steps.get(index);
        if (tearDown(step)) {
            hold();
            return;
        }
        boolean wasLow = index > 0 && steps.get(index - 1).crawl;
        if (step.crawl) mutant.setCrawling(true);
        else if (!wasLow && mutant.isCrawling()) mutant.standUp();

        Vec3 to = spot(step);
        Vec3 way = to.subtract(mutant.position());
        double side = Math.sqrt(way.x * way.x + way.z * way.z);
        double speed = step.cling ? CLIMB_SPEED : step.crawl ? CRAWL_SPEED : WALK_SPEED;
        boolean arrived;

        if (step.drop && side < 0.1D) {
            mutant.setNoGravity(false); // just fall
            mutant.setClimbing(false);
            mutant.setDeltaMovement(0.0D, mutant.getDeltaMovement().y, 0.0D);
            arrived = mutant.onGround() || mutant.getY() <= to.y + 0.05D || mutant.isInWater();
        } else {
            if (step.drop) way = new Vec3(way.x, 0.0D, way.z); // first off the edge
            double length = way.length();
            Vec3 move = length > speed ? way.scale(speed / length) : way;
            mutant.setNoGravity(true);
            mutant.setClimbing(step.cling);
            mutant.setDeltaMovement(move);
            mutant.fallDistance = 0.0F;
            face(way);
            arrived = !step.drop && length < 0.08D;
        }

        if (arrived) {
            if (!step.crawl && mutant.isCrawling()) mutant.standUp();
            index++;
            stuck = 0;
            lastLeft = Double.MAX_VALUE;
            return;
        }
        double left = to.distanceTo(mutant.position());
        stuck = left < lastLeft - 0.01D ? 0 : stuck + 1;
        lastLeft = Math.min(lastLeft, left);
        if (stuck > 20) {
            // something is in the way: forget this route and think again in a moment
            stop();
            wait = 10;
        }
    }

    private void face(Vec3 way) {
        double x = way.x;
        double z = way.z;
        if (x * x + z * z < 0.001D) { // straight up or down: look at the wall
            BlockPos feet = mutant.blockPosition();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if ((flags(feet.relative(side)) & SurfacePlanner.SOLID) != 0) {
                    x = side.getStepX();
                    z = side.getStepZ();
                    break;
                }
            }
            if (x * x + z * z < 0.001D) return;
        }
        float yaw = (float) (Math.atan2(z, x) * 180.0D / Math.PI) - 90.0F;
        mutant.setYRot(yaw);
        mutant.setYBodyRot(yaw);
    }

    /* ---------- tearing down soft blocks that are part of the route ---------- */

    private boolean tearDown(SurfacePlanner.Step step) {
        BlockPos pos = new BlockPos(step.x, step.y, step.z);
        if ((flags(pos) & SurfacePlanner.BREAKABLE) == 0) {
            pos = pos.above();
            if (step.crawl || (flags(pos) & SurfacePlanner.BREAKABLE) == 0) {
                stopBreaking();
                return false;
            }
        }
        if (!pos.equals(breaking)) {
            stopBreaking();
            breaking = pos;
        }
        BlockState state = level().getBlockState(pos);
        // glass gives way fast, wood takes longer
        int needed = 10 + (int) (state.getDestroySpeed(level(), pos) * 15.0F);
        breakTicks++;
        if (breakTicks % 8 == 0) {
            mutant.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            mutant.playSound(state.getSoundType().getHitSound(), 1.0F, 0.8F);
        }
        level().destroyBlockProgress(mutant.getId(), pos, breakTicks * 10 / needed);
        if (breakTicks >= needed) {
            level().destroyBlock(pos, true, mutant);
            stopBreaking();
        }
        return true;
    }

    private void stopBreaking() {
        if (breaking != null) level().destroyBlockProgress(mutant.getId(), breaking, -1);
        breaking = null;
        breakTicks = 0;
    }
}
