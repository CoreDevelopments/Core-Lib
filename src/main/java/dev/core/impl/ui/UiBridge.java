package dev.core.impl.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import dev.core.api.CoreLib;
import dev.core.api.config.Config;
import dev.core.api.notify.NotificationType;

/** Opens the Core Lib screens. Keeps the implementation package free of UI imports. */
public final class UiBridge {
	private UiBridge() {
	}

	/** Opens the main menu. */
	public static void openMenu() {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.screen instanceof CoreLibScreen screen) {
			screen.focusMenu();
			return;
		}

		Screen parent = minecraft.screen;
		minecraft.setScreen(new CoreLibScreen(parent, CoreLibScreen.Tab.MODULES));
	}

	/**
	 * Opens the settings screen of a module.
	 *
	 * @param moduleId the module id
	 */
	public static void openSettings(String moduleId) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!CoreLib.modules().isRegistered(moduleId)) {
			CoreLib.notify(NotificationType.WARNING, "Module not found", "No module with id '" + moduleId + "' is registered.");
			return;
		}

		Config config = CoreLib.modules().config(moduleId);

		if (config == null) {
			CoreLib.notify(NotificationType.INFO, "No settings", "This module has no settings.");
			return;
		}

		if (minecraft.screen instanceof CoreLibScreen screen) {
			screen.openModule(moduleId);
			return;
		}

		minecraft.setScreen(new CoreLibScreen(minecraft.screen, moduleId));
	}

	/** Opens the HUD drag and drop editor. */
	public static void openHudEditor() {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.screen instanceof CoreLibScreen screen) {
			screen.openHudEditor();
			return;
		}

		CoreLibScreen screen = new CoreLibScreen(minecraft.screen, CoreLibScreen.Tab.HUD);
		screen.openHudEditor();
		minecraft.setScreen(screen);
	}
}
