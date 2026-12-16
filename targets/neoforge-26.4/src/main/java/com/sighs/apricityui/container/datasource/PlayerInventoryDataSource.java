package com.sighs.apricityui.container.datasource;

import com.sighs.apricityui.container.bind.ContainerBindType;
import com.sighs.apricityui.container.filter.FilterUtil;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * 玩家背包数据源。
 */
public final class PlayerInventoryDataSource implements ContainerDataSource {
    private final ServerPlayer owner;
    private final Inventory inventory;

    public PlayerInventoryDataSource(ServerPlayer owner) {
        this.owner = owner;
        this.inventory = owner.getInventory();
    }

    @Override
    public ContainerBindType bindType() {
        return ContainerBindType.PLAYER;
    }

    @Override
    public int capacity() {
        return ContainerBindType.PLAYER_SLOT_COUNT;
    }

    @Override
    public Slot createSlot(int slotIndex, int x, int y, FilterUtil filter) {
        Slot.Section section = slotIndex < 9 ? Slot.Section.HOTBAR : Slot.Section.INVENTORY;
        return new Slot(inventory, slotIndex, x, y, section);
    }

    @Override
    public boolean stillValid(ServerPlayer player) {
        return player != null && player == owner && player.isAlive();
    }
}
