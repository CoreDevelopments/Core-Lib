package dev.core.mixin;

import net.minecraft.client.gui.screens.TitleScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.core.impl.imgui.ImGuiLayer;

/**
 * Warms the Dear ImGui overlay (fonts, shaders and font texture) while the
 * title screen is created, so the first Core Lib menu open is smooth.
 */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
	@Inject(method = "init", at = @At("TAIL"))
	private void corelib$warmImGui(CallbackInfo info) {
		ImGuiLayer.warmUp();
	}
}
