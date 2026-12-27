package dev.mutants.client;

import dev.mutants.MutantEntity;
import dev.mutants.MutantsMod;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/** Two bodies (bald and long-haired), many skins. */
public class MutantModel extends GeoModel<MutantEntity> {
    private static ResourceLocation file(String path) {
        return new ResourceLocation(MutantsMod.ID, path);
    }

    private static String body(MutantEntity mutant) {
        return mutant.hasHair() ? "dead_hair_blue" : "dead_bald_green";
    }

    @Override
    public ResourceLocation getModelResource(MutantEntity mutant) {
        return file("geo/entity/" + body(mutant) + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(MutantEntity mutant) {
        return file(String.format("textures/entity/skin_%02d.png", mutant.getVariant() + 1));
    }

    @Override
    public ResourceLocation getAnimationResource(MutantEntity mutant) {
        return file("animations/entity/" + body(mutant) + ".animation.json");
    }
}
