package dev.mutantsdance.client;

import dev.mutantsdance.MutantEntity;
import dev.mutantsdance.MutantsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** The song follows the mutant that carries it and ends when the chase ends. */
public class DanceMusic extends AbstractTickableSoundInstance {
    private final MutantEntity mutant;

    private DanceMusic(MutantEntity mutant) {
        super(MutantsMod.DANCE.get(), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.mutant = mutant;
        this.looping = true;
        this.volume = 2.0F; // heard from about 32 blocks
        follow();
    }

    public static void play(MutantEntity mutant) {
        Minecraft.getInstance().getSoundManager().play(new DanceMusic(mutant));
    }

    @Override
    public void tick() {
        if (mutant.isRemoved() || !mutant.isAlive() || !mutant.hasMusic()) stop();
        else follow();
    }

    private void follow() {
        x = mutant.getX();
        y = mutant.getY();
        z = mutant.getZ();
    }
}
