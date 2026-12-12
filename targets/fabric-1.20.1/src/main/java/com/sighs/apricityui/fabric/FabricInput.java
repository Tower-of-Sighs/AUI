package com.sighs.apricityui.fabric;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.client.Client;
import org.lwjgl.glfw.GLFW;

/**
 * Defensive entry points used by the Fabric keyboard and mouse mixins.
 */
public final class FabricInput {
    public static boolean keyPress(int key, int scanCode, int action, int modifiers) {
        if (action != GLFW.GLFW_PRESS
                && action != GLFW.GLFW_REPEAT
                && action != GLFW.GLFW_RELEASE) {
            return false;
        }
        try {
            return Client.handleKeyInput(key, scanCode, action, modifiers);
        } catch (Throwable exception) {
            ApricityUI.LOGGER.error("[AUI Fabric] keyboard dispatch failed", exception);
            return false;
        }
    }

    public static boolean mouseButton(int button, int action) {
        try {
            return Client.handleMouseButton(button, action);
        } catch (Throwable exception) {
            ApricityUI.LOGGER.error("[AUI Fabric] mouse button dispatch failed", exception);
            return false;
        }
    }

    public static boolean mouseScroll(double delta) {
        try {
            return Client.handleMouseScroll(delta);
        } catch (Throwable exception) {
            ApricityUI.LOGGER.error("[AUI Fabric] mouse scroll dispatch failed", exception);
            return false;
        }
    }
}
