package dev.mutants;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/** Ordinary wandering also fits through 1-block gaps. Chasing uses {@link SurfacePlanner} instead. */
public class CrawlNodeEvaluator extends WalkNodeEvaluator {
    @Override
    public void prepare(PathNavigationRegion region, Mob mob) {
        super.prepare(region, mob);
        entityHeight = 1;
    }
}
