package dev.core.api.module;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;

import dev.core.api.config.Config;
import org.jetbrains.annotations.Nullable;

/**
 * One feature that Core Lib hosts, shows as a card and can enable or disable.
 *
 * <p>Every callback is optional. Core Lib catches exceptions per callback,
 * logs them and (by default) auto-disables the module, so one broken module
 * cannot crash the game.
 *
 * <p>Modules must be cheap before {@link #onEnable()} is called. Mixins from
 * other mods should guard with {@code CoreLib.isEnabled("id")}.
 */
public interface Module {
	/** @return the metadata of this module */
	ModuleDescriptor descriptor();

	/**
	 * @return the settings of this module, or {@code null} when it has none
	 */
	@Nullable
	default Config config() {
		return null;
	}

	/** Called when the module turns on. */
	default void onEnable() {
	}

	/** Called when the module turns off. */
	default void onDisable() {
	}

	/** Called every client tick while the module is enabled. */
	default void onTick() {
	}

	/**
	 * Called after the vanilla HUD is drawn, while the module is enabled and in a world.
	 *
	 * @param graphics the GUI graphics
	 * @param delta    the frame delta tracker
	 */
	default void onHudRender(GuiGraphics graphics, DeltaTracker delta) {
	}

	/**
	 * Called when the player joins a world.
	 *
	 * @param level the client level
	 */
	default void onWorldJoin(ClientLevel level) {
	}

	/** Called when the player leaves a world. */
	default void onWorldLeave() {
	}

	/** Called after any setting of this module changed. */
	default void onSettingsChanged() {
	}

	/** @return the module id */
	default String id() {
		return descriptor().id();
	}

	/** @return the module display name */
	default String name() {
		return descriptor().name();
	}
}
