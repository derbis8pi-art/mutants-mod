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
        if (target == null || mutant.getAction() != Action.NONE) return;

        mutant.getLookControl().setLookAt(target, 30.0F, 30.0F);
        chaseTicks++;
        if (cooldown > 0) cooldown--;
        double distance = mutant.distanceTo(target);

        if (cooldown == 0 && distance < 2.2D) {
            if (mutant.isOnAllFours()) {
                attack(Action.BITE);
            } else {
                Action[] standing = {Action.CLAW, Action.SLAM, Action.BITE};
                attack(standing[mutant.getRandom().nextInt(standing.length)]);
            }
        } else if (cooldown == 0 && mutant.isOnAllFours() && distance > 3.5D && distance < 7.0D
                && mutant.onGround() && mutant.hasLineOfSight(target)) {
            attack(Action.POUNCE);
        } else if (!mutant.isOnAllFours() && chaseTicks > 60 && distance > 4.0D && mutant.onGround()) {
            mutant.startAction(Action.FALL);
        } else {
            mutant.getNavigation().moveTo(target, mutant.isOnAllFours() ? 1.55D : 1.15D);
        }
    }

    private void attack(Action action) {
        mutant.startAction(action);
        cooldown = 20;
    }
}
