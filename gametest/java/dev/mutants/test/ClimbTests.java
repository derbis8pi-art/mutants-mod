package dev.mutants.test;

import dev.mutants.MutantEntity;
import dev.mutants.MutantsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** A villager stands on a tower; the mutant has to get up there. */
@GameTestHolder(MutantsMod.ID)
@PrefixGameTestTemplate(false)
public class ClimbTests {
    private static void tower(GameTestHelper helper, int height, int cornice) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        }
        for (int y = 2; y < 2 + height; y++) {
            int extra = y == 1 + height ? cornice : 0; // the roof sticks out
            for (int x = 6 - extra; x <= 10 + extra; x++) {
                for (int z = 9 - extra; z <= 12 + extra; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE_BRICKS);
            }
        }
        Villager villager = helper.spawn(EntityType.VILLAGER, new BlockPos(8, 2 + height, 10));
        villager.setNoAi(true);
        MutantEntity mutant = helper.spawn(MutantsMod.MUTANT.get(), new BlockPos(8, 2, 3));
        mutant.setTarget(villager);
        int roof = helper.absolutePos(new BlockPos(8, 2 + height, 10)).getY();
        helper.succeedWhen(() -> {
            if (mutant.getY() < roof - 0.1D || !mutant.onGround()) {
                throw new GameTestAssertException("height " + height + " cornice " + cornice + ": mutant at "
                        + (mutant.getY() - roof + height) + " of " + height + ", position " + mutant.position()
                        + ", target " + mutant.getTarget());
            }
        });
    }

    @GameTest(template = "climb", timeoutTicks = 600)
    public static void wall5(GameTestHelper helper) { tower(helper, 5, 0); }

    @GameTest(template = "climb", timeoutTicks = 900)
    public static void wall20(GameTestHelper helper) { tower(helper, 20, 0); }

    @GameTest(template = "climb", timeoutTicks = 1200)
    public static void wall40(GameTestHelper helper) { tower(helper, 40, 0); }

    @GameTest(template = "climb", timeoutTicks = 900)
    public static void cornice1(GameTestHelper helper) { tower(helper, 12, 1); }

    @GameTest(template = "climb", timeoutTicks = 900)
    public static void cornice2(GameTestHelper helper) { tower(helper, 12, 2); }
}
