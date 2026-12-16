package com.sighs.apricityui.mixin;

import com.sighs.apricityui.screen.ApricityContainerScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {
    @Invoker("recalculateQuickCraftRemaining")
    protected abstract void apricityui$recalculateQuickCraftRemaining();

    @Inject(method = "extractSlots", at = @At("HEAD"), cancellable = true)
    private void apricityui$cancelVanillaSlots(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if ((Object) this instanceof ApricityContainerScreen<?> screen) {
            if (screen.pruneInvalidQuickCraftSlots()) {
                apricityui$recalculateQuickCraftRemaining();
            }
            ci.cancel();
        }
    }

    @Inject(method = "extractFloatingItem", at = @At("HEAD"), cancellable = true)
    private void apricityui$captureFloatingItem(
            GuiGraphicsExtractor guiGraphics,
            ItemStack stack,
            int x,
            int y,
            CallbackInfo ci
    ) {
        if ((Object) this instanceof ApricityContainerScreen<?> screen) {
            screen.captureFloatingItem(stack, x, y, null);
            ci.cancel();
        }
    }
}
