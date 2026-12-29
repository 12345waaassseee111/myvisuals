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
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.LiteralText;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Matrix4f;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.Iterator;

public class Visuals implements ClientModInitializer {
    private static final int SEG = 40;
    private static final double[] COS = new double[SEG + 1];
    private static final double[] SIN = new double[SEG + 1];

    static {
        for (int i = 0; i <= SEG; i++) {
            COS[i] = Math.cos(Math.PI * 2 * i / SEG);
            SIN[i] = Math.sin(Math.PI * 2 * i / SEG);
        }
    }

    // Переключатели меню
    private static final String[] NAMES = {
            "Кольцо цели", "Панель цели", "Частицы удара", "Круги прыжка", "Шляпа",
            "Шлейф", "Огоньки", "Рамка блока", "Клавиши", "FPS и координаты"};
    private final boolean[] on = {true, true, true, true, true, true, true, true, true, true};
    private boolean wasOnGround = true;
    private LivingEntity target;
    private long targetUntil;
    private String info = "";
    private final ArrayDeque<Vec3d> trail = new ArrayDeque<>();
    private final ArrayDeque<Jump> jumps = new ArrayDeque<>();

    private Matrix4f matrix;
    private Vec3d cam;
    private BufferBuilder buf;

    private static class Jump {
        final Vec3d pos;
        final long time = System.currentTimeMillis();
        Jump(Vec3d pos) { this.pos = pos; }
    }

    @Override
    public void onInitializeClient() {
        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("My Visuals меню", GLFW.GLFW_KEY_RIGHT_SHIFT, "My Visuals"));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (toggle.wasPressed()) mc.openScreen(new Menu());
            if (mc.player == null) {
                trail.clear();
                jumps.clear();
                target = null;
                return;
            }
            boolean ground = mc.player.isOnGround();
            if (wasOnGround && !ground && mc.player.getVelocity().y > 0) {
                jumps.add(new Jump(new Vec3d(mc.player.getX(), mc.player.getY() + 0.02, mc.player.getZ())));
            }
            wasOnGround = ground;

            Vec3d now = mc.player.getPos();
            if (trail.isEmpty() || trail.peekLast().squaredDistanceTo(now) > 0.01) trail.add(now);
            else trail.poll();
            while (trail.size() > 16) trail.poll();

            info = "My Visuals | " + mc.fpsDebugString.split(" ")[0] + " FPS | "
                    + (int) Math.floor(mc.player.getX()) + " "
                    + (int) Math.floor(mc.player.getY()) + " "
                    + (int) Math.floor(mc.player.getZ());
        });

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClient && entity instanceof LivingEntity) {
                target = (LivingEntity) entity;
                targetUntil = System.currentTimeMillis() + 3000;
                for (int i = 0; on[2] && i < 10; i++) {
                    world.addParticle(i % 2 == 0 ? ParticleTypes.END_ROD : ParticleTypes.WITCH,
                            entity.getX(), entity.getY() + entity.getHeight() / 2, entity.getZ(),
                            (world.random.nextDouble() - 0.5) * 0.3,
                            (world.random.nextDouble() - 0.5) * 0.3,
                            (world.random.nextDouble() - 0.5) * 0.3);
                }
            }
            return ActionResult.PASS;
        });

        WorldRenderEvents.AFTER_ENTITIES.register(this::renderWorld);
        HudRenderCallback.EVENT.register(this::renderHud);
    }

    // Переливающийся цвет от голубого к розовому
    private static int color(double offset) {
        float t = (MathHelper.sin((float) (System.currentTimeMillis() % 100000 / 600.0 + offset)) + 1) / 2;
        return MathHelper.hsvToRgb(0.52f + 0.38f * t, 0.65f, 1f);
    }

    private void v(double x, double y, double z, int rgb, int a) {
        buf.vertex(matrix, (float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z))
                .color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, a).next();
    }

    // Светящееся кольцо с плавным затуханием
    private void ring(double x, double y, double z, double r, double tail, int alpha) {
        buf.begin(GL11.GL_TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
        for (int i = 0; i <= SEG; i++) {
            int c = color(Math.PI * 2 * i / SEG);
            double px = x + COS[i] * r, pz = z + SIN[i] * r;
            v(px, y, pz, c, alpha);
            v(px, y + tail, pz, c, 0);
        }
        Tessellator.getInstance().draw();
    }

    private void renderWorld(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;

        float d = ctx.tickDelta();
        cam = ctx.camera().getPos();
        matrix = ctx.matrixStack().peek().getModel();
        buf = Tessellator.getInstance().getBuffer();
        long time = System.currentTimeMillis();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableTexture();
        RenderSystem.disableCull();
        RenderSystem.disableAlphaTest();
        RenderSystem.depthMask(false);
        RenderSystem.shadeModel(GL11.GL_SMOOTH);

        // Кольцо вокруг цели
        if (on[0] && target != null && target.isAlive() && target.world == mc.world && time < targetUntil) {
            double phase = time % 100000 / 400.0;
            double x = MathHelper.lerp((double) d, target.prevX, target.getX());
            double y = MathHelper.lerp((double) d, target.prevY, target.getY());
            double z = MathHelper.lerp((double) d, target.prevZ, target.getZ());
            ring(x, y + target.getHeight() * (Math.sin(phase) + 1) / 2, z,
                    target.getWidth() * 0.9, -Math.cos(phase) * 0.35, 220);
        }

        // Круги от прыжков
        for (Iterator<Jump> it = jumps.iterator(); it.hasNext(); ) {
            Jump j = it.next();
            double age = (time - j.time) / 800.0;
            if (age >= 1) {
                it.remove();
                continue;
            }
            if (!on[3]) continue;
            double r = 0.3 + age * 1.3;
            buf.begin(GL11.GL_TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
            for (int i = 0; i <= SEG; i++) {
                int c = color(Math.PI * 2 * i / SEG);
                v(j.pos.x + COS[i] * r, j.pos.y, j.pos.z + SIN[i] * r, c, (int) (230 * (1 - age)));
                v(j.pos.x + COS[i] * r * 0.65, j.pos.y, j.pos.z + SIN[i] * r * 0.65, c, 0);
            }
            Tessellator.getInstance().draw();
        }

        if (!mc.options.getPerspective().isFirstPerson() && !mc.player.isInvisible()) {
            double x = MathHelper.lerp((double) d, mc.player.prevX, mc.player.getX());
            double y = MathHelper.lerp((double) d, mc.player.prevY, mc.player.getY());
            double z = MathHelper.lerp((double) d, mc.player.prevZ, mc.player.getZ());

            // Шлейф за игроком
            if (on[5] && trail.size() > 1) {
                buf.begin(GL11.GL_TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
                int i = 0;
                for (Vec3d p : trail) {
                    int a = 150 * i / trail.size();
                    int c = color(i * 0.3);
                    v(p.x, p.y + 0.1, p.z, c, a);
                    v(p.x, p.y + 0.9, p.z, c, 0);
                    i++;
                }
                Tessellator.getInstance().draw();
            }

            if (on[4]) {
                // Конусная шляпа
                double top = y + mc.player.getHeight() + 0.04;
                buf.begin(GL11.GL_TRIANGLE_FAN, VertexFormats.POSITION_COLOR);
                v(x, top + 0.3, z, color(0), 210);
                for (int i = 0; i <= SEG; i++) {
                    v(x + COS[i] * 0.6, top, z + SIN[i] * 0.6, color(Math.PI * 2 * i / SEG), 130);
                }
                Tessellator.getInstance().draw();
            }

            // Два огонька вокруг игрока
            for (int k = 0; on[6] && k < 2; k++) {
                double a = time % 100000 / 500.0 + Math.PI * k;
                ring(x + Math.cos(a) * 0.8, y + 1 + Math.sin(a * 2) * 0.25, z + Math.sin(a) * 0.8,
                        0.07, 0.12, 255);
            }
        }

        // Неоновая рамка блока под прицелом
        HitResult hit = mc.crosshairTarget;
        if (on[7] && hit != null && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = ((BlockHitResult) hit).getBlockPos();
            VoxelShape shape = mc.world.getBlockState(pos).getOutlineShape(mc.world, pos);
            if (!shape.isEmpty()) box(shape.getBoundingBox(), pos);
        }

        RenderSystem.shadeModel(GL11.GL_FLAT);
        RenderSystem.depthMask(true);
        RenderSystem.enableAlphaTest();
        RenderSystem.enableCull();
        RenderSystem.enableTexture();
        RenderSystem.disableBlend();
    }

    private void box(Box b, BlockPos p) {
        double e = 0.003;
        double[] x = {p.getX() + b.minX - e, p.getX() + b.maxX + e};
        double[] y = {p.getY() + b.minY - e, p.getY() + b.maxY + e};
        double[] z = {p.getZ() + b.minZ - e, p.getZ() + b.maxZ + e};
        RenderSystem.lineWidth(3f);
        buf.begin(GL11.GL_LINES, VertexFormats.POSITION_COLOR);
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                v(x[0], y[i], z[j], color(0), 255);
                v(x[1], y[i], z[j], color(2), 255);
                v(x[i], y[0], z[j], color(1), 255);
                v(x[i], y[1], z[j], color(3), 255);
                v(x[i], y[j], z[0], color(2), 255);
                v(x[i], y[j], z[1], color(4), 255);
            }
        }
        Tessellator.getInstance().draw();
        RenderSystem.lineWidth(1f);
    }

    private void panel(MatrixStack ms, int x, int y, int w, int h, boolean active) {
        DrawableHelper.fill(ms, x, y, x + w, y + h, active ? 0xC0FFFFFF : 0x90000000);
        DrawableHelper.fill(ms, x, y + h - 1, x + w, y + h, 0xFF000000 | color(x * 0.05));
    }

    private void key(MatrixStack ms, KeyBinding k, String name, int x, int y, int w) {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean down = k.isPressed();
        panel(ms, x, y, w, 18, down);
        mc.textRenderer.draw(ms, name, x + (w - mc.textRenderer.getWidth(name)) / 2f, y + 5,
                down ? 0x000000 : 0xFFFFFF);
    }

    private void renderHud(MatrixStack ms, float delta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.debugEnabled) return;

        if (on[9]) {
            panel(ms, 5, 5, mc.textRenderer.getWidth(info) + 10, 15, false);
            mc.textRenderer.drawWithShadow(ms, info, 10, 8, 0xFFFFFF);
        }

        if (on[8]) {
            key(ms, mc.options.keyForward, "W", 25, 26, 18);
            key(ms, mc.options.keyLeft, "A", 5, 46, 18);
            key(ms, mc.options.keyBack, "S", 25, 46, 18);
            key(ms, mc.options.keyRight, "D", 45, 46, 18);
            key(ms, mc.options.keyJump, "SPACE", 5, 66, 58);
        }

        // Панель цели
        if (on[1] && target != null && target.isAlive() && System.currentTimeMillis() < targetUntil) {
            int x = mc.getWindow().getScaledWidth() / 2 + 12;
            int y = mc.getWindow().getScaledHeight() / 2 + 12;
            String name = target.getName().getString();
            int w = Math.max(100, mc.textRenderer.getWidth(name) + 12);
            float hp = MathHelper.clamp(target.getHealth() / target.getMaxHealth(), 0f, 1f);
            panel(ms, x, y, w, 30, false);
            mc.textRenderer.drawWithShadow(ms, name, x + 6, y + 5, 0xFFFFFF);
            DrawableHelper.fill(ms, x + 6, y + 19, x + w - 6, y + 24, 0x80FFFFFF);
            DrawableHelper.fill(ms, x + 6, y + 19, x + 6 + (int) ((w - 12) * hp), y + 24, 0xFF000000 | color(0));
        }
    }

    private class Menu extends Screen {
        Menu() {
            super(new LiteralText("My Visuals"));
        }

        @Override
        protected void init() {
            for (int i = 0; i < NAMES.length; i++) {
                final int n = i;
                addButton(new ButtonWidget(width / 2 - 154 + (i % 2) * 158, height / 2 - 60 + (i / 2) * 24,
                        150, 20, label(n), button -> {
                    on[n] = !on[n];
                    button.setMessage(label(n));
                }));
            }
        }

        private LiteralText label(int i) {
            return new LiteralText(NAMES[i] + (on[i] ? ": §aВКЛ" : ": §cВЫКЛ"));
        }

        @Override
        public void render(MatrixStack ms, int mouseX, int mouseY, float delta) {
            renderBackground(ms);
            textRenderer.drawWithShadow(ms, "My Visuals",
                    (width - textRenderer.getWidth("My Visuals")) / 2f, height / 2f - 80, color(0));
            super.render(ms, mouseX, mouseY, delta);
        }

        @Override
        public boolean keyPressed(int key, int scanCode, int modifiers) {
            if (key == GLFW.GLFW_KEY_RIGHT_SHIFT) {
                onClose();
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
