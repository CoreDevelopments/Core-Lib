/**
 * Core Lib mixins.
 *
 * <p>Core Lib ships no gameplay mixins. Everything a module needs is available
 * through Fabric API events (client tick, HUD elements, commands and resource
 * reloads), so modules cannot clash with render mods such as Sodium, Iris or
 * Embeddium. The only two client mixins here belong to the Dear ImGui layer and
 * only draw the ImGui overlay after the frame and release it when the game
 * closes: {@code GameRendererMixin} and {@code MinecraftMixin}.
 *
 * <p>Modules that want their own mixins can add them with
 * {@code "corelib"}.mixins.json.
 */
package dev.core.mixin;
