package com.sighs.apricityui.world;

import com.sighs.apricityui.ApricityUI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.common.EventBusSubscriber;

@EventBusSubscriber(modid = ApricityUI.MODID, value = Dist.CLIENT)
public class WorldWindowTestSpawner {
    private static final String TEST_DOC_PATH = "tests/world-window-acceptance.html";
    private static final int TEST_MAX_DISTANCE = 8;
    private static final float TEST_FOLLOW_FACTOR = 0.3f;
    private static WorldWindow lastWindow;
    private static ClientLevel lastLevel;

    static boolean shouldReleaseWindow(boolean connected, boolean sameLevel, boolean registered) {
        return !connected || !sameLevel || !registered;
    }

    private static void releaseWindow() {
        WorldWindow window = lastWindow;
        lastWindow = null;
        lastLevel = null;
        // A document close / WorldWindow.tick may already have removed it.
        if (window != null && WorldWindow.windows.contains(window)) WorldWindow.removeWindow(window);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean connected = mc.level != null && mc.player != null;
        if (lastWindow != null && shouldReleaseWindow(connected, lastLevel == mc.level,
                WorldWindow.windows.contains(lastWindow))) releaseWindow();
        if (!connected) {
            WorldProjection.FRAME.clear();
            return;
        }

        Vec3 playerPos = mc.player.position();
        AABB search = new AABB(playerPos, playerPos).inflate(64.0);
        ArmorStand target = null;
        for (ArmorStand stand : mc.level.getEntitiesOfClass(ArmorStand.class, search)) {
            if (stand.getName() != null && "auitest".equals(stand.getName().getString())) {
                target = stand;
                break;
            }
        }

        if (target == null) {
            releaseWindow();
            return;
        }

        Vec3 base = target.position().add(0.0, 1.5, 0.0);
        if (lastWindow == null) {
            WorldWindow window = new WorldWindow(TEST_DOC_PATH, base, TEST_MAX_DISTANCE);
            window.setFollow(true);
            window.setFollowFactor(TEST_FOLLOW_FACTOR);
            window.setFacing(true);
            WorldWindow.addWindow(window);
            lastWindow = window;
            lastLevel = mc.level;
        }
        lastWindow.setPosition(base);
    }
}
