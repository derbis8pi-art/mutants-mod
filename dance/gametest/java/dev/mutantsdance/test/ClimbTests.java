package dev.mutantsdance.test;

import dev.mutantsdance.MutantEntity;
import dev.mutantsdance.MutantsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** A villager stands on a tower; the mutant has to get up there. */
@GameTestHolder(MutantsMod.ID)
@PrefixGameTestTemplate(false)
public class ClimbTests {
    /** The test world is not always empty above the floor, so clear it first. */
    private static void clear(GameTestHelper helper, int top) {
        for (int x = -3; x < 35; x++) {
            for (int z = -3; z < 35; z++) {
                for (int y = 2; y < top; y++) {
                    var state = helper.getBlockState(new BlockPos(x, y, z));
                    if (!state.isAir() && !state.is(Blocks.BARRIER)) {
                        if (x == 16 && z == 17) System.out.println("FOUND " + y + " " + state);
                        helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                    }
                }
            }
        }
    }

    private static void tower(GameTestHelper helper, int height, int cornice) {
        clear(helper, height + 12);
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        }
        for (int y = 2; y < 2 + height; y++) {
            int extra = y == 1 + height ? cornice : 0; // the roof sticks out
            for (int x = 14 - extra; x <= 18 + extra; x++) {
                for (int z = 17 - extra; z <= 20 + extra; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE_BRICKS);
            }
        }
        Villager villager = helper.spawn(EntityType.VILLAGER, new BlockPos(16, 2 + height, 18));
        villager.setNoAi(true);
        MutantEntity mutant = helper.spawn(MutantsMod.MUTANT.get(), new BlockPos(16, 2, 11));
        mutant.setTarget(villager);
        villager.setInvulnerable(false);
        villager.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0D);
        villager.setHealth(1000.0F);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        int[] ticks = {0};
        int[] high = {0};
        helper.onEachTick(() -> {
            if (!mutant.isRemoved() && mutant.getY() > helper.absolutePos(BlockPos.ZERO).getY() + height + 0.5D && high[0]++ < 60) {
                System.out.println("HIGH " + height + "/" + cornice + " y=" + (mutant.getY() - helper.absolutePos(BlockPos.ZERO).getY())
                        + " z=" + (mutant.getZ() - helper.absolutePos(BlockPos.ZERO).getZ()) + " hit=" + mutant.horizontalCollision + " " + mutant.debugState());
            }
            if (ticks[0]++ % 20 != 0 || ticks[0] > 600) return;
            var path = mutant.getNavigation().getPath();
            System.out.println("TRACE " + height + "/" + cornice + " t=" + ticks[0] + " rel="
                    + String.format("%.2f %.2f %.2f", mutant.getX() - origin.getX(), mutant.getY() - origin.getY(), mutant.getZ() - origin.getZ())
                    + " climb=" + mutant.isClimbing() + " crawl=" + mutant.isCrawling() + " action=" + mutant.getAction()
                    + " hit=" + mutant.horizontalCollision + " own=" + (mutant.getTarget() == villager)
                    + " path=" + (path == null ? "none" : path.canReach() + " " + path.getNextNodeIndex() + "/" + path.getNodeCount()));
        });
        int roof = helper.absolutePos(new BlockPos(16, 2 + height, 18)).getY();
        helper.succeedWhen(() -> {
            if (mutant.getY() < roof - 0.1D || !mutant.onGround()) {
                throw new GameTestAssertException("height " + height + " cornice " + cornice + ": mutant at "
                        + (mutant.getY() - roof + height) + " of " + height + ", position " + mutant.position()
                        + ", target " + mutant.getTarget());
            }
            mutant.discard();
            villager.discard();
        });
    }

    @GameTest(template = "climb", batch = "wall5", timeoutTicks = 600)
    public static void wall5(GameTestHelper helper) { tower(helper, 5, 0); }

    @GameTest(template = "climb", batch = "wall20", timeoutTicks = 900)
    public static void wall20(GameTestHelper helper) { tower(helper, 20, 0); }

    @GameTest(template = "climb", batch = "wall40", timeoutTicks = 1200)
    public static void wall40(GameTestHelper helper) { tower(helper, 40, 0); }

    @GameTest(template = "climb", batch = "cornice1", timeoutTicks = 900)
    public static void cornice1(GameTestHelper helper) { tower(helper, 12, 1); }

    @GameTest(template = "climb", batch = "cornice2", timeoutTicks = 900)
    public static void cornice2(GameTestHelper helper) { tower(helper, 12, 2); }

    @GameTest(template = "climb", batch = "wall56", timeoutTicks = 1200)
    public static void wall56(GameTestHelper helper) { tower(helper, 56, 0); }

    @GameTest(template = "climb", batch = "cornice3", timeoutTicks = 900)
    public static void cornice3(GameTestHelper helper) { tower(helper, 20, 3); }

    @GameTest(template = "climb", batch = "dance", timeoutTicks = 400)
    public static void dance(GameTestHelper helper) {
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        }
        Villager villager = helper.spawn(EntityType.VILLAGER, new BlockPos(16, 2, 18));
        villager.setNoAi(true);
        MutantEntity mutant = helper.spawn(MutantsMod.MUTANT.get(), new BlockPos(16, 2, 15));
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(mutant.getTarget() == null, "attacks someone who is not a player");
            mutant.startDance();
        });
        helper.runAfterDelay(100, () -> helper.assertTrue(mutant.isDancing(), "stopped dancing too soon"));
        helper.runAfterDelay(220, () -> {
            helper.assertTrue(villager.getHealth() == villager.getMaxHealth(), "villager was hurt");
            mutant.discard();
            villager.discard();
            helper.succeed();
        });
    }
}
