package dev.mutants;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

    /* ---------- following ---------- */

    void stop() {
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

    /** Called every tick while there is an enemy to chase. */
    void tick(LivingEntity target) {
        if (wait > 0) wait--;
        age++;
        BlockPos goal = BlockPos.containing(target.getX(), target.getY() + 0.2D, target.getZ());

        boolean falling = isActive() && steps.get(index).drop && !mutant.onGround();
        boolean moved = plannedFor != null && plannedFor.distManhattan(goal) >= 2;
        if (!falling && wait == 0 && (!isActive() || moved || age > 60)) plan(goal);

        if (mutant.distanceTo(target) < mutant.reach(target) * 0.8D && mutant.hasLineOfSight(target)) {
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

    private void plan(BlockPos goal) {
        boolean mayBreak = ForgeEventFactory.getMobGriefingEvent(level(), mutant);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        SurfacePlanner planner = new SurfacePlanner((x, y, z) -> flags(at.set(x, y, z)), mayBreak);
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
