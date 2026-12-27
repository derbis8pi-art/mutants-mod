package dev.mutants;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;

/** Scream, chase on two legs, drop to all fours, attack. */
public class MutantCombatGoal extends Goal {
    private final MutantEntity mutant;
    private int chaseTicks;
    private int cooldown;
    private Path path;

    /*
     * Attribute 0.25 x 1.46 = 0.365, which is about 5.6 blocks per second: a sprinting player.
     * Mob speed on the ground grows with the square of this value.
     */
    private static final double RUN = 1.46D;
    private static final double CRAWL = 1.2D;

    public MutantCombatGoal(MutantEntity mutant) {
        this.mutant = mutant;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mutant.getTarget();
        return target != null && target.isAlive();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        chaseTicks = 0;
        cooldown = 0;
        path = null;
        mutant.setChasing(true);
        if (mutant.getAction() == Action.NONE && !mutant.isOnAllFours()) mutant.startAction(Action.SCREAM);
    }

    @Override
    public void stop() {
        mutant.setChasing(false);
        mutant.setForcing(false);
        mutant.getNavigation().stop();
    }

    @Override
    public void tick() {
        LivingEntity target = mutant.getTarget();
        if (target == null) return;

        Action action = mutant.getAction();
        mutant.getLookControl().setLookAt(target, 30.0F, 30.0F);
        chaseTicks++;
        if (cooldown > 0) cooldown--;
        double distance = mutant.distanceTo(target);

        // screaming, slamming and getting up happen in place, everything else keeps running
        if (action == Action.SCREAM || action == Action.SLAM || action == Action.GET_UP) return;

        if (action == Action.NONE && cooldown == 0) {
            if (distance < mutant.reach(target) && mutant.hasLineOfSight(target)) {
                if (mutant.isCrawling() || mutant.isClimbing()) {
                    mutant.doHurtTarget(target);
                    cooldown = 20;
                } else if (mutant.isOnAllFours()) {
                    attack(Action.BITE);
                } else {
                    Action[] standing = {Action.CLAW, Action.SLAM, Action.BITE};
                    attack(standing[mutant.getRandom().nextInt(standing.length)]);
                }
            } else if (mutant.isOnAllFours() && !mutant.isCrawling() && distance > 3.5D && distance < 7.0D
                    && mutant.onGround() && mutant.hasLineOfSight(target) && mutant.safeToward(target)) {
                attack(Action.POUNCE);
            } else if (!mutant.isOnAllFours() && !mutant.isCrawling() && !mutant.isClimbing() && chaseTicks > 100 && distance > 4.0D
                    && mutant.onGround()) {
                mutant.startAction(Action.FALL);
            }
        }
        move(target);
    }

    private void move(LivingEntity target) {
        if (mutant.isClimbing()) return; // do not change the route halfway up a wall

        if (chaseTicks % 10 == 0 || path == null) {
            path = mutant.getNavigation().createPath(target, 1);
        }
        boolean stuckAtEnd = path != null && !path.canReach()
                && (path.isDone() || path.getEndNode() == null
                || path.getEndNode().asBlockPos().distToCenterSqr(mutant.position()) < 4.0D);
        // No route: go straight at the target (and climb what is in the way), but never off a roof.
        double dx = target.getX() - mutant.getX();
        double dz = target.getZ() - mutant.getZ();
        boolean force = (path == null || stuckAtEnd)
                && dx * dx + dz * dz < 40.0D * 40.0D
                && mutant.getY() - target.getY() < 4.0D
                && mutant.safeToward(target);
        mutant.setForcing(force);
        if (force) {
            mutant.getNavigation().stop();
            mutant.getMoveControl().setWantedPosition(target.getX(), target.getY(), target.getZ(), RUN);
        } else if (path != null) {
            // follow the path, also a partial one: it ends at the closest safe spot
            mutant.getNavigation().moveTo(path, mutant.isCrawling() ? CRAWL : RUN);
        }
    }

    private void attack(Action action) {
        mutant.startAction(action);
        cooldown = 20;
    }
}
