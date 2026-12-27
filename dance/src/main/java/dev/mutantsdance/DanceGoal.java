package dev.mutantsdance;

import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/** Keeps a dancing mutant on the spot. */
public class DanceGoal extends Goal {
    private final MutantEntity mutant;

    public DanceGoal(MutantEntity mutant) {
        this.mutant = mutant;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public boolean canUse() {
        return mutant.isDancing();
    }

    @Override
    public void start() {
        mutant.getNavigation().stop();
    }
}
