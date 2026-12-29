package my.visuals;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.option
.KeyBinding;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Matrix4f;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

public class Visuals implements ClientModInitializer {
    private boolean enabled = true;
    private Entity target;
    private long targetUntil;

    @Override
    public void onInitializeClient() {
        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("My Visuals on/off", GLFW.GLFW_KEY_RIGHT_SHIFT, "My Visuals"));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (toggle.wasPressed()) enabled = !enabled;
        });

        // Частицы при ударе и запоминание цели
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (enabled && world.isClient && entity instanceof LivingEntity) {
                target = entity;
                targetUntil = System.currentTimeMillis() + 3000;
                for (int i = 0; i < 20; i++) {
                    world.addParticle(ParticleTypes.END_ROD,
                            entity.getX(), entity.getY() + entity.getHeight() / 2, entity.getZ(),
                            (world.random.nextDouble() - 0.5) * 0.35,
                            (world.random.nextDouble() - 0.5) * 0.35,
                            (world.random.nextDouble() - 0.5) * 0.35);
                }
            }
            return ActionResult.PASS;
        });

        WorldRenderEvents.AFTER_ENTITIES.register(this::renderWorld);
        HudRenderCallback.EVENT.register(this::renderHud);
    }

    // Переливающийся цвет: от голубого к фиолетовому
    private static Color color(double offset) {
        double t = (Math.sin(System.currentTimeMillis() / 600.0 + offset) + 1) / 2;
        return Color.getHSBColor((float) (0.55 + 0.25 * t), 0.65f, 1f);
    }

    private static void vertex(BufferBuilder b, Matrix4f m, double x, double y, double z, Color c, int a) {
        b.vertex(m, (float) x, (float) y, (float) z).color(c.getRed(), c.getGreen(), c.getBlue(), a).next();
    }

    private void renderWorld(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!enabled || mc.player == null) return;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableTexture();
        RenderSystem.disableCull();
        RenderSystem.disableAlphaTest();
        RenderSystem.depthMask(false);
        RenderSystem.shadeModel(GL11.GL_SMOOTH);

        // Кольцо, плавающее вверх-вниз вокруг того, кого ударили
        if (target != null && target.isAlive() && target.world == mc.world
                && System.currentTimeMillis() < targetUntil) {
            double phase = System.currentTimeMillis() / 400.0;
            double y = target.getHeight() * (Math.sin(phase) + 1) / 2;
            double tail = -Math.cos(phase) * 0.35;
            double r = target.getWidth() * 0.9;
            draw(ctx, target, y, GL11.GL_TRIANGLE_STRIP, (b, m) -> {
                for (int i = 0; i <= 60; i++) {
                    double a = Math.PI * 2 * i / 60;
                    Color c = color(a);
                    vertex(b, m, Math.cos(a) * r, 0, Math.sin(a) * r, c, 220);
                    vertex(b, m, Math.cos(a) * r, tail, Math.sin(a) * r, c, 0);
                }
            });
        }

        // Конусная шляпа (видна в виде от третьего лица, F5)
        if (!mc.options.getPerspective().isFirstPerson() && !mc.player.isInvisible()) {
            double top = mc.player.getHeight() + (mc.player.isInSneakingPose() ? 0.02 : 0.05);
            draw(ctx, mc.player, top, GL11.GL_TRIANGLE_FAN, (b, m) -> {
                vertex(b, m, 0, 0.3, 0, color(0), 200);
                for (int i = 0; i <= 60; i++) {
                    double a = Math.PI * 2 * i / 60;
                    vertex(b, m, Math.cos(a) * 0.6, 0, Math.sin(a) * 0.6, color(a), 130);
                }
            });
        }

        RenderSystem.shadeModel(GL11.GL_FLAT);
        RenderSystem.depthMask(true);
        RenderSystem.enableAlphaTest();
        RenderSystem.enableCull();
        RenderSystem.enableTexture();
        RenderSystem.disableBlend();
    }

    private interface Shape { void build(BufferBuilder b, Matrix4f m); }

    private void draw(WorldRenderContext ctx, Entity e, double yOffset, int mode, Shape shape) {
        float d = ctx.tickDelta();
        Vec3d cam = ctx.camera().getPos();
        MatrixStack ms = ctx.matrixStack();
        ms.push();
        ms.translate(MathHelper.lerp(d, e.prevX, e.getX()) - cam.x,
                MathHelper.lerp(d, e.prevY, e.getY()) - cam.y + yOffset,
                MathHelper.lerp(d, e.prevZ, e.getZ()) - cam.z);
        BufferBuilder b = Tessellator.getInstance().getBuffer();
        b.begin(mode, VertexFormats.POSITION_COLOR);
        shape.build(b, ms.peek().getModel());
        Tessellator.getInstance().draw();
        ms.pop();
    }

    private void renderHud(MatrixStack ms, float delta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!enabled || mc.player == null || mc.options.debugEnabled) return;
        String[] lines = {
                "My Visuals | " + mc.fpsDebugString.split(" ")[0] + " FPS",
                String.format("XYZ %.0f %.0f %.0f", mc.player.getX(), mc.player.getY(), mc.player.getZ())
        };
        for (int i = 0; i < lines.length; i++) {
            int y = 6 + i * 16;
            int w = mc.textRenderer.getWidth(lines[i]);
            DrawableHelper.fill(ms, 5, y, 15 + w, y + 14, 0x90000000);
            DrawableHelper.fill(ms, 5, y, 7, y + 14, color(i).getRGB());
            mc.textRenderer.drawWithShadow(ms, lines[i], 11, y + 3, 0xFFFFFF);
        }
    }
}
