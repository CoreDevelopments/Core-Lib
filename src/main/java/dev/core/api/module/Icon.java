package dev.core.api.module;

import net.minecraft.resources.Identifier;

/**
 * A module icon: either a vanilla item or a texture path.
 *
 * <p>Example:
 * <pre>{@code
 * Icon.item("minecraft:enchanted_book");
 * Icon.texture("mymod:textures/gui/glint.png");
 * }</pre>
 */
public record Icon(Kind kind, Identifier location) {
	/** The icon source type. */
	public enum Kind {
		ITEM,
		TEXTURE
	}

	/**
	 * Uses an item as the icon.
	 *
	 * @param itemId the item id, for example {@code "minecraft:iron_sword"}
	 * @return the icon
	 */
	public static Icon item(String itemId) {
		return new Icon(Kind.ITEM, parse(itemId));
	}

	/**
	 * Uses a texture as the icon. The texture is drawn as a 16x16 quad.
	 *
	 * @param textureId the texture path, for example {@code "mymod:textures/gui/icon.png"}
	 * @return the icon
	 */
	public static Icon texture(String textureId) {
		return new Icon(Kind.TEXTURE, parse(textureId));
	}

	private static Identifier parse(String id) {
		try {
			return Identifier.parse(id);
		} catch (Exception exception) {
			throw new IllegalArgumentException("Invalid icon id: " + id, exception);
		}
	}
}
