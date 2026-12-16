package com.sighs.apricityui.registry;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.screen.ApricityContainerMenu;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;

import java.lang.reflect.Constructor;

public final class ClientMenuScreens {
    private static final String CONTAINER_SCREEN_CLASS = "com.sighs.apricityui.screen.ApricityContainerScreen";
    private static final DependentDeferredRegister.MenuScreen MENU_SCREENS =
            DependentDeferredRegister.createMenuScreens(ApricityUI.MODID);

    static {
        MENU_SCREENS.registerScreen(ApricityMenus.APRICITY_CONTAINER, ClientMenuScreens::createScreen);
    }

    public static void register(IEventBus modEventBus) {
        MENU_SCREENS.register(modEventBus);
    }

    @SuppressWarnings("unchecked")
    private static AbstractContainerScreen<ApricityContainerMenu> createScreen(ApricityContainerMenu menu, Inventory inventory, Component title) {
        try {
            Class<?> screenClass = Class.forName(CONTAINER_SCREEN_CLASS);
            Constructor<?> constructor = screenClass.getConstructor(ApricityContainerMenu.class, Inventory.class, Component.class);
            return (AbstractContainerScreen<ApricityContainerMenu>) constructor.newInstance(menu, inventory, title);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to create Apricity container screen", exception);
        }
    }
}
