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
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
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

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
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

    public static class Opt {
        final String id, name;
        final int tab;
        final float min, max, step;
        public float val;
        Opt(String id, String name, int tab, float val, float min, float max, float step) {
            this.id = id; this.name = name; this.tab = tab; this.val = val;
            this.min = min; this.max = max; this.step = step;
        }
        boolean toggle() { return step == 0; }
    }

    private static final String[] TABS = {"Бой", "Игрок", "Мир", "HUD", "Руки"};
    private static final String[] THEMES = {"Неон", "Огонь", "Изумруд", "Радуга"};
    public static final Map<String, Opt> OPTS = new LinkedHashMap<>();

    private static void flag(String id, String name, int tab, boolean def) {
        OPTS.put(id, new Opt(id, name, tab, def ? 1 : 0, 0, 1, 0));
    }

    private static void num(String id, String name, int tab, float def, float min, float max, float step) {
        OPTS.put(id, new Opt(id, name, tab, def, min, max, step));
    }

    static {
        flag("ring", "Кольцо цели", 0, true);
        flag("targethud", "Панель цели", 0, true);
        flag("hit", "Частицы удара", 0, true);
        num("count", "Кол-во частиц", 0, 10, 2, 30, 2);
        flag("cross", "Крутящийся прицел", 0, false);
        flag("hat", "Шляпа", 1, true);
        num("hatsize", "Размер шляпы", 1, 0.6f, 0.3f, 1.2f, 0.1f);
        flag("trail", "Шлейф", 1, true);
        flag("orbs", "Огоньки", 1, true);
        flag("jump", "Круги прыжка", 1, true);
        flag("block", "Рамка блока", 2, true);
        flag("bright", "Полная яркость", 2, false);
        num("time", "Время (0 выкл, 1 день, 2 закат, 3 ночь)", 2, 0, 0, 3, 1);
        num("theme", "Цветовая тема", 2, 0, 0, 3, 1);
        flag("info", "FPS и координаты", 3, true);
        flag("keys", "Клавиши", 3, true);
        flag("armor", "Броня", 3, true);
        flag("potions", "Эффекты зелий", 3, true);
        num("handx", "Рука: в стороны", 4, 0, -0.6f, 0.6f, 0.05f);
        num("handy", "Рука: высота", 4, 0, -0.6f, 0.6f, 0.05f);
        num("handz", "Рука: дальность", 4, 0, -0.8f, 0.4f, 0.05f);
        num("handsize", "Размер предмета", 4, 1, 0.4f, 1.6f, 0.1f);
    }

    public static float get(String id) { return OPTS.get(id).val; }
    private static boolean on(String id) { return get(id) > 0; }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("myvisuals.properties"); }

    private static void load() {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file())) {
            p.load(in);
            for (Opt o : OPTS.values()) {
                o.val = MathHelper.clamp(Float.parseFloat(p.getProperty(o.id, "" + o.val)), o.min, o.max);
            }
        } catch (Exception ignored) {
            // первый запуск: настроек ещё нет
        }
    }

    private static void save() {
        Properties p = new Properties();
        for (Opt o : OPTS.values()) p.setProperty(o.id, "" + o.val);
        try (OutputStream out = Files.newOutputStream(file())) {
            p.store(out, "My Visuals");
        } catch (Exception ignored) {
            // не удалось сохранить, игра продолжает работать
        }
    }

    private double oldGamma = -1;
    private int restoreSlot = -1;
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

        load();
        KeyBinding pearl = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("Бросить перл", GLFW.GLFW_KEY_V, "My Visuals"));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (toggle.wasPressed()) mc.openScreen(new Menu());
            if (mc.player == null) {
                trail.clear();
                jumps.clear();
                target = null;
                return;
            }
            // Возврат слота после перла
            if (restoreSlot >= 0) {
                mc.player.inventory.selectedSlot = restoreSlot;
                restoreSlot = -1;
            }
            while (pearl.wasPressed()) {
                if (mc.player.getItemCooldownManager().isCoolingDown(Items.ENDER_PEARL)) continue;
                for (int i = 0; i < 9; i++) {
                    if (mc.player.inventory.getStack(i).getItem() == Items.ENDER_PEARL) {
                        if (restoreSlot < 0) restoreSlot = mc.player.inventory.selectedSlot;
                        mc.player.inventory.selectedSlot = i;
                        mc.interactionManager.interactItem(mc.player, mc.world, Hand.MAIN_HAND);
                        break;
                    }
                }
            }

            if (on("bright")) {
                if (oldGamma < 0) oldGamma = Math.min(mc.options.gamma, 1.0);
                mc.options.gamma = 16;
            } else if (oldGamma >= 0 || mc.options.gamma > 1) {
                mc.options.gamma = oldGamma >= 0 ? oldGamma : 1;
                oldGamma = -1;
            }
            if (on("time")) {
                long[] times = {1000L, 12500L, 18000L};
                mc.world.setTimeOfDay(times[(int) get("time") - 1]);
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
                for (int i = 0; on("hit") && i < (int) get("count"); i++) {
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

    // Переливающийся цвет по выбранной теме
    private static int color(double offset) {
        float time = (float) (System.currentTimeMillis() % 100000 / 600.0 + offset);
        float t = (MathHelper.sin(time) + 1) / 2;
        int theme = (int) get("theme");
        if (theme == 1) return MathHelper.hsvToRgb(0.14f * t, 0.85f, 1f);
        if (theme == 2) return MathHelper.hsvToRgb(0.33f + 0.15f * t, 0.75f, 1f);
        if (theme == 3) return MathHelper.hsvToRgb((time / 6.2832f) % 1f, 0.7f, 1f);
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
        if (on("ring") && target != null && target.isAlive() && target.world == mc.world && time < targetUntil) {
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
            if (!on("jump")) continue;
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
            if (on("trail") && trail.size() > 1) {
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

            if (on("hat")) {
                // Конусная шляпа
                double top = y + mc.player.getHeight() + 0.04;
                buf.begin(GL11.GL_TRIANGLE_FAN, VertexFormats.POSITION_COLOR);
                v(x, top + 0.3, z, color(0), 210);
                for (int i = 0; i <= SEG; i++) {
                    v(x + COS[i] * get("hatsize"), top, z + SIN[i] * get("hatsize"), color(Math.PI * 2 * i / SEG), 130);
                }
                Tessellator.getInstance().draw();
            }

            // Два огонька вокруг игрока
            for (int k = 0; on("orbs") && k < 2; k++) {
                double a = time % 100000 / 500.0 + Math.PI * k;
                ring(x + Math.cos(a) * 0.8, y + 1 + Math.sin(a * 2) * 0.25, z + Math.sin(a) * 0.8,
                        0.07, 0.12, 255);
            }
        }

        // Неоновая рамка блока под прицелом
        HitResult hit = mc.crosshairTarget;
        if (on("block") && hit != null && hit.getType() == HitResult.Type.BLOCK) {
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

        if (on("info")) {
            panel(ms, 5, 5, mc.textRenderer.getWidth(info) + 10, 15, false);
            mc.textRenderer.drawWithShadow(ms, info, 10, 8, 0xFFFFFF);
        }

        if (on("keys")) {
            key(ms, mc.options.keyForward, "W", 25, 26, 18);
            key(ms, mc.options.keyLeft, "A", 5, 46, 18);
            key(ms, mc.options.keyBack, "S", 25, 46, 18);
            key(ms, mc.options.keyRight, "D", 45, 46, 18);
            key(ms, mc.options.keyJump, "SPACE", 5, 66, 58);
        }

        int sw = mc.getWindow().getScaledWidth();
        int sh = mc.getWindow().getScaledHeight();
        if (on("cross")) {
            double a = System.currentTimeMillis() % 100000 / 300.0;
            for (int i = 0; i < 4; i++) {
                int x = sw / 2 + (int) Math.round(Math.cos(a + i * Math.PI / 2) * 7);
                int y = sh / 2 + (int) Math.round(Math.sin(a + i * Math.PI / 2) * 7);
                DrawableHelper.fill(ms, x - 1, y - 1, x + 1, y + 1, 0xFF000000 | color(i));
            }
        }
        if (on("armor")) {
            int x = sw / 2 + 70;
            for (ItemStack stack : mc.player.getArmorItems()) {
                if (!stack.isEmpty()) {
                    mc.getItemRenderer().renderInGuiWithOverrides(stack, x, sh - 56);
                    mc.getItemRenderer().renderGuiItemOverlay(mc.textRenderer, stack, x, sh - 56);
                }
                x -= 18;
            }
        }
        if (on("potions")) {
            int y = 90;
            for (StatusEffectInstance e : mc.player.getStatusEffects()) {
                int sec = e.getDuration() / 20;
                String line = e.getEffectType().getName().getString() + " " + (e.getAmplifier() + 1)
                        + "  " + sec / 60 + ":" + (sec % 60 < 10 ? "0" : "") + sec % 60;
                panel(ms, 5, y, mc.textRenderer.getWidth(line) + 10, 15, false);
                mc.textRenderer.drawWithShadow(ms, line, 10, y + 3, 0xFFFFFF);
                y += 17;
            }
        }

        // Панель цели
        if (on("targethud") && target != null && target.isAlive() && System.currentTimeMillis() < targetUntil) {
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
        private int tab;

        Menu() {
            super(new LiteralText("My Visuals"));
        }

        private int left() { return width / 2 - 160; }
        private int top() { return height / 2 - 100; }

        private String value(Opt o) {
            if (o.id.equals("theme")) return THEMES[(int) o.val];
            if (o.step >= 1) return "" + (int) o.val;
            return "" + Math.round(o.val * 100) / 100f;
        }

        @Override
        public void render(MatrixStack ms, int mx, int my, float delta) {
            int x = left(), y = top();
            renderBackground(ms);
            fill(ms, x, y, x + 320, y + 200, 0xE8101018);
            fill(ms, x, y, x + 320, y + 2, 0xFF000000 | color(0));
            fill(ms, x, y + 2, x + 80, y + 200, 0x60000000);
            textRenderer.drawWithShadow(ms, "My Visuals", x + 10, y + 10, color(0));
            for (int i = 0; i < TABS.length; i++) {
                int ty = y + 30 + i * 22;
                if (i == tab) fill(ms, x + 4, ty, x + 76, ty + 18, 0x80000000 | color(i));
                textRenderer.drawWithShadow(ms, TABS[i], x + 12, ty + 5, 0xFFFFFF);
            }
            int row = 0;
            for (Opt o : OPTS.values()) {
                if (o.tab != tab) continue;
                int ry = y + 10 + row++ * 26;
                boolean hover = mx >= x + 86 && mx < x + 314 && my >= ry && my < ry + 22;
                fill(ms, x + 86, ry, x + 314, ry + 22, hover ? 0x40FFFFFF : 0x20FFFFFF);
                String name = textRenderer.trimToWidth(o.name, o.toggle() ? 180 : 130);
                textRenderer.drawWithShadow(ms, name, x + 92, ry + 7, 0xFFFFFF);
                if (o.toggle()) {
                    int knob = o.val > 0 ? x + 296 : x + 284;
                    fill(ms, x + 282, ry + 6, x + 310, ry + 16, o.val > 0 ? 0xFF000000 | color(row) : 0xFF404048);
                    fill(ms, knob, ry + 5, knob + 12, ry + 17, 0xFFFFFFFF);
                } else {
                    textRenderer.drawWithShadow(ms, "<", x + 232, ry + 7, color(row));
                    String v = value(o);
                    textRenderer.drawWithShadow(ms, v, x + 270 - textRenderer.getWidth(v) / 2f, ry + 7, 0xFFFFFF);
                    textRenderer.drawWithShadow(ms, ">", x + 302, ry + 7, color(row));
                }
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            int x = left(), y = top();
            for (int i = 0; i < TABS.length; i++) {
                if (mx >= x + 4 && mx < x + 76 && my >= y + 30 + i * 22 && my < y + 48 + i * 22) {
                    tab = i;
                    return true;
                }
            }
            int row = 0;
            for (Opt o : OPTS.values()) {
                if (o.tab != tab) continue;
                int ry = y + 10 + row++ * 26;
                if (mx < x + 86 || mx >= x + 314 || my < ry || my >= ry + 22) continue;
                if (o.toggle()) {
                    o.val = o.val > 0 ? 0 : 1;
                } else {
                    // клик слева от значения убавляет, справа прибавляет
                    float next = o.val + (mx < x + 270 ? -o.step : o.step);
                    o.val = MathHelper.clamp(Math.round(next * 100) / 100f, o.min, o.max);
                }
                save();
                return true;
            }
            return false;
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
