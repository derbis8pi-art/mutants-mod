package dev.mutants;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/** Scream, chase on two legs, drop to all fours, attack. */
public class MutantCombatGoal extends Goal {
    private final MutantEntity mutant;
    private int chaseTicks;
    private int cooldown;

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
        mutant.setChasing(true);
        if (mutant.getAction() == Action.NONE && !mutant.isOnAllFours()) mutant.startAction(Action.SCREAM);
    }

    @Override
    public void stop() {
        mutant.setChasing(false);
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
    }

    private void attack(Action action) {
        mutant.startAction(action);
        cooldown = 20;
    }
}
