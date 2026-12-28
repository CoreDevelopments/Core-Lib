package dev.core.api.module;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Immutable metadata for a module: the things a card shows and the registry uses.
 *
 * <p>Build one with {@link #of(String, String)}:
 * <pre>{@code
 * ModuleDescriptor.of("my_feature", "My Feature")
 *     .description("Animated glint with presets")
 *     .version("2.1.0")
 *     .author("You")
 *     .category(ModuleCategory.VISUAL)
 *     .iconItem("minecraft:enchanted_book")
 *     .enabledByDefault(true)
 *     .build();
 * }</pre>
 */
public record ModuleDescriptor(
	String id,
	String name,
	String description,
	String version,
	String author,
	ModuleCategory category,
	Icon icon,
	boolean enabledByDefault,
	boolean requiresReload,
	List<String> requires
) {
	private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_]+");

	/**
	 * Starts a descriptor.
	 *
	 * @param id   the unique module id, lower case letters, digits and underscores
	 * @param name the display name
	 * @return a builder
	 */
	public static Builder of(String id, String name) {
		return new Builder(id, name);
	}

	/** @return true when this module needs the other module to be enabled */
	public boolean requiresModule(String moduleId) {
		return requires.contains(moduleId);
	}

	/** A fluent builder for {@link ModuleDescriptor}. */
	public static final class Builder {
		private final String id;
		private final String name;
		private String description = "";
		private String version = "1.0.0";
		private String author = "";
		private ModuleCategory category = ModuleCategory.MISC;
		private Icon icon = Icon.item("minecraft:paper");
		private boolean enabledByDefault;
		private boolean requiresReload;
		private final List<String> requires = new ArrayList<>();

		private Builder(String id, String name) {
			if (id == null || !ID_PATTERN.matcher(id).matches()) {
				throw new IllegalArgumentException("Module id must match [a-z0-9_]+, got: " + id);
			}

			if (name == null || name.isBlank()) {
				throw new IllegalArgumentException("Module name must not be blank");
			}

			this.id = id;
			this.name = name;
		}

		/** Sets the short, one line description. */
		public Builder description(String value) {
			this.description = value == null ? "" : value;
			return this;
		}

		/** Sets the module version shown on the card. */
		public Builder version(String value) {
			this.version = value == null || value.isBlank() ? "1.0.0" : value;
			return this;
		}

		/** Sets the author shown next to the module name. */
		public Builder author(String value) {
			this.author = value == null ? "" : value;
			return this;
		}

		/** Sets the category metadata, used by mods and tools. */
		public Builder category(ModuleCategory value) {
			this.category = value == null ? ModuleCategory.MISC : value;
			return this;
		}

		/** Sets the icon. */
		public Builder icon(Icon value) {
			this.icon = value == null ? Icon.item("minecraft:paper") : value;
			return this;
		}

		/** Uses an item as the icon. */
		public Builder iconItem(String itemId) {
			return icon(Icon.item(itemId));
		}

		/** Uses a texture as the icon. */
		public Builder iconTexture(String textureId) {
			return icon(Icon.texture(textureId));
		}

		/** Enables this module the first time it is installed. */
		public Builder enabledByDefault(boolean value) {
			this.enabledByDefault = value;
			return this;
		}

		/** Enabled on first install. */
		public Builder enabledByDefault() {
			return enabledByDefault(true);
		}

		/** Shows the "reload needed" hint after a toggle. */
		public Builder requiresReload(boolean value) {
			this.requiresReload = value;
			return this;
		}

		/** Declares module ids that must be enabled before this module can enable. */
		public Builder requires(String... moduleIds) {
			if (moduleIds != null) {
				for (String moduleId : moduleIds) {
					if (moduleId != null && !moduleId.isBlank() && !requires.contains(moduleId)) {
						requires.add(moduleId);
					}
				}
			}

			return this;
		}

		/** Builds the descriptor. */
		public ModuleDescriptor build() {
			return new ModuleDescriptor(
				id,
				name,
				description,
				version,
				author,
				category,
				icon,
				enabledByDefault,
				requiresReload,
				List.copyOf(requires)
			);
		}
	}
}
