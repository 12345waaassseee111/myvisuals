package my.visuals.mixin;

import my.visuals.Visuals;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemRenderer.class)
public class HandMixin {
    @Inject(method = "renderFirstPersonItem", at = @At("HEAD"))
    private void myvisuals$before(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
            float swing, ItemStack item, float equip, MatrixStack matrices,
            VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        float side = hand == Hand.MAIN_HAND ? 1 : -1;
        float size = Visuals.get("handsize");
        matrices.push();
        matrices.translate(Visuals.get("handx") * side, Visuals.get("handy"), Visuals.get("handz"));
        // масштаб вокруг места руки, чтобы предмет не уезжал из кадра
        matrices.translate(0.56 * side, -0.52, -0.72);
        matrices.scale(size, size, size);
        matrices.translate(-0.56 * side, 0.52, 0.72);
    }

    @Inject(method = "renderFirstPersonItem", at = @At("RETURN"))
    private void myvisuals$after(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
            float swing, ItemStack item, float equip, MatrixStack matrices,
            VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        matrices.pop();
    }
}
