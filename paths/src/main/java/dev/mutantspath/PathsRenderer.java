package dev.mutantspath;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** Draws the lines, the squares on the block faces and the letters. */
@Mod.EventBusSubscriber(modid = PathsMod.ID, value = Dist.CLIENT)
public class PathsRenderer {
    private static final int LINE = 0x20E050;   // straight at the enemy
    private static final int WALK = 0xFFD500;   // on top of a block
    private static final int WALL = 0xFF2D20;
    private static final int CEILING = 0xB040E0;
    private static final int CRAWL = 0x2070FF;
    private static final double SIZE = 0.4D;    // half the side of a square, a block is 0.5

    private record Label(Vec3 at, String text, int color) {}

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        PathsMod.latest = new CompoundTag();
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        ListTag list = PathsMod.latest.getList("mutants", Tag.TAG_COMPOUND);
        if (mc.level == null || list.isEmpty()) return;

        float partial = event.getPartialTick();
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f matrix = pose.last().pose();
        List<Label> labels = new ArrayList<>();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        // twice: faint through walls, then bright where it can really be seen
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 0) RenderSystem.disableDepthTest();
            else RenderSystem.enableDepthTest();
            float alpha = pass == 0 ? 0.25F : 0.65F;
            BufferBuilder out = Tesselator.getInstance().getBuilder();
            out.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            labels.clear();
            for (int i = 0; i < list.size(); i++) {
                CompoundTag way = list.getCompound(i);
                Entity mob = mc.level.getEntity(way.getInt("mob"));
                if (way.getByte("mode") == 1) {
                    Entity target = mc.level.getEntity(way.getInt("target"));
                    if (mob == null || target == null) continue;
                    Vec3 head = mob.getPosition(partial).add(0.0D, mob.getBbHeight() * 0.9D, 0.0D);
                    Vec3 end = target.getPosition(partial).add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
                    line(out, matrix, camera, head, end, LINE, pass == 0 ? alpha : 0.9F);
                    labels.add(new Label(head.add(0.0D, 0.6D, 0.0D), "А", LINE));
                    labels.add(new Label(end.add(0.0D, 1.4D, 0.0D), "Б", WALL));
                } else {
                    route(out, matrix, camera, way, alpha, labels);
                }
            }
            Tesselator.getInstance().end();
        }
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        pose.popPose();

        MultiBufferSource.BufferSource text = mc.renderBuffers().bufferSource();
        for (Label label : labels) {
            pose.pushPose();
            pose.translate(label.at.x - camera.x, label.at.y - camera.y, label.at.z - camera.z);
            pose.mulPose(event.getCamera().rotation());
            pose.scale(-0.05F, -0.05F, 0.05F);
            mc.font.drawInBatch(label.text, -mc.font.width(label.text) / 2.0F, -4.0F, 0xFF000000 | label.color, false,
                    pose.last().pose(), text, Font.DisplayMode.SEE_THROUGH, 0x90000000, 0xF000F0);
            pose.popPose();
        }
        text.endBatch();
    }

    private static void route(BufferBuilder out, Matrix4f matrix, Vec3 camera, CompoundTag way, float alpha,
                              List<Label> labels) {
        int[] p = way.getIntArray("points");
        int done = way.getInt("done");
        Vec3 last = null;
        for (int k = 0; k * 4 + 3 < p.length; k++) {
            Vec3 centre = new Vec3(p[k * 4] * 0.5D, p[k * 4 + 1] * 0.5D, p[k * 4 + 2] * 0.5D);
            Direction facing = Direction.from3DDataValue(p[k * 4 + 3] & 7);
            boolean low = (p[k * 4 + 3] & 8) != 0;
            int color = low ? CRAWL : facing == Direction.UP ? WALK : facing == Direction.DOWN ? CEILING : WALL;
            Vec3 lifted = centre.add(facing.getStepX() * 0.02D, facing.getStepY() * 0.02D, facing.getStepZ() * 0.02D);
            float a = k < done ? alpha * 0.4F : alpha; // already passed: pale
            square(out, matrix, lifted, facing, color, a);
            if (last != null) line(out, matrix, camera, last, lifted, color, a);
            last = lifted;
            if (k == 0) labels.add(new Label(lifted.add(0.0D, 0.7D, 0.0D), "А", LINE));
        }
        int[] goal = way.getIntArray("goal");
        if (goal.length == 3) {
            Vec3 b = new Vec3(goal[0] + 0.5D, goal[1] + 0.02D, goal[2] + 0.5D);
            square(out, matrix, b, Direction.UP, WALL, alpha);
            labels.add(new Label(b.add(0.0D, 2.4D, 0.0D), "Б", WALL));
        }
    }

    private static void square(BufferBuilder out, Matrix4f matrix, Vec3 c, Direction facing, int color, float alpha) {
        Vec3 u = facing.getAxis() == Direction.Axis.X ? new Vec3(0, 0, SIZE) : new Vec3(SIZE, 0, 0);
        Vec3 v = facing.getAxis() == Direction.Axis.Y ? new Vec3(0, 0, SIZE) : new Vec3(0, SIZE, 0);
        quad(out, matrix, c.subtract(u).subtract(v), c.add(u).subtract(v), c.add(u).add(v), c.subtract(u).add(v), color, alpha);
    }

    /** A thin ribbon turned towards the camera. */
    private static void line(BufferBuilder out, Matrix4f matrix, Vec3 camera, Vec3 a, Vec3 b, int color, float alpha) {
        Vec3 side = b.subtract(a).cross(camera.subtract(a.add(b).scale(0.5D))).normalize().scale(0.035D);
        quad(out, matrix, a.add(side), b.add(side), b.subtract(side), a.subtract(side), color, alpha);
    }

    private static void quad(BufferBuilder out, Matrix4f matrix, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, float alpha) {
        for (Vec3 v : new Vec3[] {a, b, c, d}) {
            out.vertex(matrix, (float) v.x, (float) v.y, (float) v.z)
                    .color((color >> 16 & 255) / 255.0F, (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F, alpha)
                    .endVertex();
        }
    }
}
