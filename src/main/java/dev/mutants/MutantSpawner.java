package dev.mutants;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * Puts 0 to 4 mutants into every chunk around the players, by day and by night, in any light and any
 * biome. A chunk is topped up again after a while. Peaceful and "/gamerule doMobSpawning false" stop it.
 */
@Mod.EventBusSubscriber(modid = MutantsMod.ID)
public class MutantSpawner {
    private static final int PER_CHUNK = 4;           // the most in one chunk
    private static final int RADIUS = 4;              // chunks around a player
    private static final int REFILL_TICKS = 2400;     // two minutes
    private static final int CHUNKS_PER_SECOND = 8;   // fill up gradually, no lag spike
    private static final int MOST_AROUND_PLAYER = 160;
    private static final double NOT_CLOSER = 24.0D;   // never pop up right next to somebody

    private static final Map<ResourceKey<Level>, Map<Long, Long>> FILLED = new HashMap<>();

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        FILLED.clear();
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (level.getGameTime() % 20 != 0 || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;

        Map<Long, Long> filled = FILLED.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        long now = level.getGameTime();
        int left = CHUNKS_PER_SECOND;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) continue;
            int around = level.getEntitiesOfClass(MutantEntity.class, player.getBoundingBox().inflate(80.0D, 384.0D, 80.0D)).size();
            ChunkPos middle = player.chunkPosition();
            // nearest chunks first
            for (int r = 0; r <= RADIUS; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        if (left == 0 || around >= MOST_AROUND_PLAYER) break;
                        ChunkPos chunk = new ChunkPos(middle.x + dx, middle.z + dz);
                        Long last = filled.get(chunk.toLong());
                        if (last != null && now - last < REFILL_TICKS) continue;
                        if (!level.isPositionEntityTicking(chunk.getWorldPosition())) continue;
                        filled.put(chunk.toLong(), now);
                        left--;
                        around += fill(level, chunk);
                    }
                }
            }
        }
    }

    /** @return how many were added */
    private static int fill(ServerLevel level, ChunkPos chunk) {
        RandomSource random = level.getRandom();
        int here = level.getEntitiesOfClass(MutantEntity.class, new AABB(chunk.getMinBlockX(), level.getMinBuildHeight(),
                chunk.getMinBlockZ(), chunk.getMaxBlockX() + 1, level.getMaxBuildHeight(), chunk.getMaxBlockZ() + 1)).size();
        int wanted = random.nextInt(PER_CHUNK + 1) - here;
        int added = 0;
        for (int attempt = 0; attempt < 16 && added < wanted; attempt++) {
            BlockPos pos = ground(level, chunk.getMinBlockX() + random.nextInt(16), chunk.getMinBlockZ() + random.nextInt(16));
            if (pos == null || level.hasNearbyAlivePlayer(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, NOT_CLOSER)
                    || !level.noCollision(MutantsMod.MUTANT.get().getAABB(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D))) {
                continue;
            }
            MutantEntity mutant = MutantsMod.MUTANT.get().create(level);
            if (mutant == null) break;
            mutant.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
            ForgeEventFactory.onFinalizeSpawn(mutant, level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null, null);
            level.addFreshEntityWithPassengers(mutant);
            added++;
        }
        return added;
    }

    /** A dry place to stand in this column: the surface, or any floor where there is a roof (the Nether). */
    private static BlockPos ground(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, 0, z);
        int top;
        int bottom;
        if (level.dimensionType().hasCeiling()) {
            top = level.getMinBuildHeight() + 2 + level.getRandom().nextInt(level.dimensionType().logicalHeight() - 6);
            bottom = Math.max(level.getMinBuildHeight() + 1, top - 32);
        } else {
            top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            bottom = top;
            if (top <= level.getMinBuildHeight()) return null;
        }
        for (int y = top; y >= bottom; y--) {
            BlockState floor = level.getBlockState(pos.setY(y - 1));
            if (floor.getCollisionShape(level, pos).isEmpty() || !floor.getFluidState().isEmpty()) continue;
            pos.setY(y);
            if (level.getFluidState(pos).isEmpty()) return pos.immutable();
        }
        return null;
    }
}
