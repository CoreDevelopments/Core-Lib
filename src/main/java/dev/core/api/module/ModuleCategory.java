package dev.core.api.module;

/**
 * A module group such as Combat or Visual.
 *
 * <p>Stored on the module descriptor as metadata for mods and tools that build
 * their own lists. Core Lib screens do not show the category on cards or pages.
 */
public enum ModuleCategory {
	COMBAT("Combat", 0xFFE05C5C),
	VISUAL("Visual", 0xFF6AA9FF),
	UTILITY("Utility", 0xFF58D6A2),
	WORLD("World", 0xFFB58CFF),
	SOCIAL("Social", 0xFFFF8FD1),
	MISC("Misc", 0xFFB8C0CC);

	private final String displayName;
	private final int color;

	ModuleCategory(String displayName, int color) {
		this.displayName = displayName;
		this.color = color;
	}

	/** @return the name shown in the UI */
	public String displayName() {
		return displayName;
	}

	/** @return the chip color (ARGB) */
	public int color() {
		return color;
	}
}
