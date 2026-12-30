package dev.mutantspath;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/** The server part: asks the mutants around every player where they are going and sends that over. */
@Mod(PathsMod.ID)
public class PathsMod {
    public static final String ID = "mutantspath";

    /** What this computer last heard from the server; only the client reads it. */
    static volatile CompoundTag latest = new CompoundTag();

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ID, "main"), () -> "1", "1"::equals, "1"::equals);

    public PathsMod() {
        CHANNEL.messageBuilder(CompoundTag.class, 0)
                .encoder((tag, buffer) -> buffer.writeNbt(tag))
                .decoder(FriendlyByteBuf::readNbt)
                .consumerMainThread((tag, context) -> latest = tag)
                .add();
        MinecraftForge.EVENT_BUS.addListener(this::tick);
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 2 != 0) return;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            ListTag list = new ListTag();
            for (Mob mob : player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(64.0D),
                    mob -> mob instanceof Supplier<?> && mob.isAlive())) {
                if (((Supplier<?>) mob).get() instanceof CompoundTag way && !way.isEmpty()) {
                    way.putInt("mob", mob.getId());
                    list.add(way);
                }
            }
            CompoundTag tag = new CompoundTag();
            tag.put("mutants", list);
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), tag);
        }
    }
}
