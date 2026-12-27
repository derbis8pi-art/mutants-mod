package dev.mutantsdance.client;

import dev.mutantsdance.MutantEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class MutantRenderer extends GeoEntityRenderer<MutantEntity> {
    public MutantRenderer(EntityRendererProvider.Context context) {
        super(context, new MutantModel());
        shadowRadius = 0.5F;
    }

    /** The death animation replaces the vanilla "tip over sideways" effect. */
    @Override
    protected float getDeathMaxRotation(MutantEntity mutant) {
        return 0.0F;
    }
}
