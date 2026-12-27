package dev.mutantsdance.client;

import dev.mutantsdance.MutantEntity;
import dev.mutantsdance.MutantsMod;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class MutantModel extends GeoModel<MutantEntity> {
    private static ResourceLocation file(String folder, MutantEntity mutant, String ending) {
        return new ResourceLocation(MutantsMod.ID, folder + "/entity/" + MutantEntity.VARIANTS[mutant.getVariant()] + ending);
    }

    @Override
    public ResourceLocation getModelResource(MutantEntity mutant) {
        return file("geo", mutant, ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(MutantEntity mutant) {
        return file("textures", mutant, ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(MutantEntity mutant) {
        return file("animations", mutant, ".animation.json");
    }
}
