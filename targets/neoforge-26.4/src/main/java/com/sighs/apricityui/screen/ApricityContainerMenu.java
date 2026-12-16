package com.sighs.apricityui.screen;

import com.sighs.apricityui.container.PlayerInventorySlotOrder;
import com.sighs.apricityui.container.SlotLayout;
import com.sighs.apricityui.container.bind.ContainerBindType;
import com.sighs.apricityui.container.datasource.FilterableSlot;
import com.sighs.apricityui.container.datasource.ContainerDataSource;
import com.sighs.apricityui.container.datasource.MenuFilteredResourceHandlerSlot;
import com.sighs.apricityui.container.filter.FilterUtil;
import com.sighs.apricityui.registry.ApricityMenus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import javax.annotation.Nonnull;
import java.util.*;

/**
 * Apricity 容器菜单，使用 SlotLayout 描述布局。
 */
public class ApricityContainerMenu extends AbstractContainerMenu {
    private final SlotLayout layout;
    private final Inventory playerInventory;
    private final ArrayList<ContainerDataSource> activeSources = new ArrayList<>();
    private final ServerPlayer owner;
    private final Map<String, Map<String, FilterUtil>> declaredFiltersBySelector;

    private int customSlotCount = 0;
    private int playerSlotStart = -1;
    private int playerSlotEnd = -1;

    /**
     * 客户端反序列化构造。
     */
    public ApricityContainerMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        this(containerId, playerInventory, readLayout(extraData), Map.of(), Map.of(), null);
    }

    public ApricityContainerMenu(int containerId, Inventory playerInventory, SlotLayout layout) {
        this(containerId, playerInventory, layout, Map.of(), Map.of(), null);
    }

    public ApricityContainerMenu(int containerId,
                                 Inventory playerInventory,
                                 SlotLayout layout,
                                 Map<String, ContainerDataSource> containerSources,
                                 Map<String, Map<Integer, FilterUtil>> filtersByLocalIndex,
                                 ServerPlayer owner) {
        this(containerId, playerInventory, layout, containerSources, filtersByLocalIndex, Map.of(), owner);
    }

    public ApricityContainerMenu(int containerId,
                                 Inventory playerInventory,
                                 SlotLayout layout,
                                 Map<String, ContainerDataSource> containerSources,
                                 Map<String, Map<Integer, FilterUtil>> filtersByLocalIndex,
                                 Map<String, Map<String, FilterUtil>> declaredFiltersBySelector,
                                 ServerPlayer owner) {
        super(ApricityMenus.APRICITY_CONTAINER.get(), containerId);
        this.playerInventory = playerInventory;
        this.layout = Objects.requireNonNull(layout, "SlotLayout 不能为空");
        this.owner = owner;
        this.declaredFiltersBySelector = copyDeclaredFilters(declaredFiltersBySelector);
        initializeSlots(
                containerSources == null ? Map.of() : containerSources,
                filtersByLocalIndex == null ? Map.of() : filtersByLocalIndex
        );
    }

    private static SlotLayout readLayout(FriendlyByteBuf extraData) {
        if (extraData == null) {
            throw new IllegalStateException("容器打开失败：服务端未提供 SlotLayout（extraData 为空）");
        }
        return SlotLayout.read(extraData);
    }

    public static ApricityContainerMenu createClientOnly(Inventory playerInventory, String templatePath) {
        return new ApricityContainerMenu(-1, playerInventory, SlotLayout.createUiOnly(templatePath));
    }

    private static Map<String, Map<String, FilterUtil>> copyDeclaredFilters(
            Map<String, Map<String, FilterUtil>> raw
    ) {
        if (raw == null || raw.isEmpty()) return Map.of();
        LinkedHashMap<String, Map<String, FilterUtil>> copied = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, FilterUtil>> entry : raw.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) continue;
            LinkedHashMap<String, FilterUtil> selectors = new LinkedHashMap<>();
            for (Map.Entry<String, FilterUtil> selector : entry.getValue().entrySet()) {
                if (selector.getKey() != null && !selector.getKey().isBlank() && selector.getValue() != null) {
                    selectors.put(selector.getKey(), selector.getValue());
                }
            }
            if (!selectors.isEmpty()) copied.put(entry.getKey(), Map.copyOf(selectors));
        }
        return Map.copyOf(copied);
    }

    private void initializeSlots(Map<String, ContainerDataSource> containerSources,
                                 Map<String, Map<Integer, FilterUtil>> filtersByLocalIndex) {
        activeSources.clear();
        customSlotCount = 0;
        playerSlotStart = -1;
        playerSlotEnd = -1;

        if (layout.isUiOnly()) return;

        LinkedHashSet<String> initializedCustomPools = new LinkedHashSet<>();
        ArrayList<SlotLayout.ContainerEntry> sortedEntries = new ArrayList<>(layout.containers());
        sortedEntries.sort(Comparator.comparingInt(SlotLayout.ContainerEntry::baseIndex));

        for (SlotLayout.ContainerEntry entry : sortedEntries) {
            if (ContainerBindType.isPlayer(entry.bindType())) continue;
            if (entry.capacity() <= 0) continue;

            String customPoolKey = entry.baseIndex() + ":" + entry.capacity();
            if (!initializedCustomPools.add(customPoolKey)) continue;

            ContainerDataSource source = containerSources.get(entry.id());
            Map<Integer, FilterUtil> entryFilters = filtersByLocalIndex.getOrDefault(entry.id(), Map.of());
            int resolvedCapacity = entry.capacity();
            SimpleContainer fallback = source == null ? new SimpleContainer(Math.max(1, resolvedCapacity)) : null;

            for (int localIndex = 0; localIndex < resolvedCapacity; localIndex++) {
                Slot slot = source == null
                        ? new UiSlot(fallback, localIndex, 0, 0)
                        : source.createSlot(localIndex, 0, 0, entryFilters.get(localIndex));
                addSlot(slot);
            }

            if (source != null && !activeSources.contains(source)) {
                activeSources.add(source);
            }
        }

        customSlotCount = slots.size();

        int playerPoolCapacity = resolvePlayerPoolCapacity(layout.containers());
        if (playerPoolCapacity > 0) {
            playerSlotStart = slots.size();
            addPlayerInventorySlots(playerInventory, playerPoolCapacity);
            playerSlotEnd = slots.size();
        }
    }

    private int resolvePlayerPoolCapacity(List<SlotLayout.ContainerEntry> entries) {
        int max = 0;
        for (SlotLayout.ContainerEntry entry : entries) {
            if (!ContainerBindType.isPlayer(entry.bindType())) continue;
            max = Math.max(max, entry.capacity());
        }
        return Math.min(ContainerBindType.PLAYER_SLOT_COUNT, Math.max(0, max));
    }

    private void addPlayerInventorySlots(Inventory playerInventory, int capacity) {
        int normalized = Math.max(0, Math.min(ContainerBindType.PLAYER_SLOT_COUNT, capacity));
        for (int menuRelativeIndex = 0; menuRelativeIndex < normalized; menuRelativeIndex++) {
            int playerInventoryIndex = PlayerInventorySlotOrder.menuRelativeIndexToPlayerInventoryIndex(
                    menuRelativeIndex, normalized);
            addSlot(new UiSlot(playerInventory, playerInventoryIndex, 0, 0));
        }
    }

    public SlotLayout getLayout() {
        return layout;
    }

    public String getTemplatePath() {
        return layout.templatePath();
    }

    public Inventory getPlayerInventory() {
        return playerInventory;
    }

    public boolean hasContainer(String containerId) {
        return layout.findContainer(containerId) != null;
    }

    public Integer resolveGlobalSlotIndex(String containerId, int localSlotIndex) {
        SlotLayout.ContainerEntry entry = layout.findContainer(containerId);
        if (entry == null) return null;

        if (ContainerBindType.isPlayer(entry.bindType())) {
            if (localSlotIndex < 0 || localSlotIndex >= entry.capacity()) return null;
            int playerPoolCapacity = playerSlotEnd - playerSlotStart;
            int menuRelativeIndex = PlayerInventorySlotOrder.playerInventoryIndexToMenuRelativeIndex(
                    localSlotIndex, playerPoolCapacity);
            if (menuRelativeIndex < 0) return null;
            int resolved = playerSlotStart + menuRelativeIndex;
            return resolved >= 0 && resolved < slots.size() ? resolved : null;
        }

        Integer resolved = entry.resolveGlobalSlotIndex(localSlotIndex);
        if (resolved == null) return null;
        if (resolved < 0 || resolved >= slots.size()) return null;
        return resolved;
    }

    public List<ContainerSlotRef> getContainerSlotRefs(String containerId) {
        SlotLayout.ContainerEntry entry = layout.findContainer(containerId);
        if (entry == null || entry.capacity() <= 0) return List.of();
        ArrayList<ContainerSlotRef> refs = new ArrayList<>(entry.capacity());
        for (int localIndex = 0; localIndex < entry.capacity(); localIndex++) {
            Integer globalIndex = resolveGlobalSlotIndex(containerId, localIndex);
            if (globalIndex == null) continue;
            refs.add(new ContainerSlotRef(localIndex, globalIndex));
        }
        return List.copyOf(refs);
    }

    /**
     * 仅接受本菜单服务端保存的 selector 声明，并把其规则与同一槽位既有规则求交。
     */
    public boolean installSelectorFilter(String containerId, String selector, List<Integer> localIndices) {
        if (owner == null || containerId == null || containerId.isBlank() || selector == null || selector.isBlank()) {
            return false;
        }
        FilterUtil declared = declaredFiltersBySelector
                .getOrDefault(containerId, Map.of())
                .get(selector);
        if (declared == null || localIndices == null || localIndices.isEmpty()) return false;

        SlotLayout.ContainerEntry entry = layout.findContainer(containerId);
        if (entry == null || ContainerBindType.isPlayer(entry.bindType())) return false;

        boolean installed = false;
        LinkedHashSet<Integer> uniqueIndices = new LinkedHashSet<>(localIndices);
        for (Integer localIndex : uniqueIndices) {
            if (localIndex == null || localIndex < 0 || localIndex >= entry.capacity()) continue;
            Integer globalIndex = resolveGlobalSlotIndex(containerId, localIndex);
            if (globalIndex == null || globalIndex < 0 || globalIndex >= slots.size()) continue;
            Slot slot = slots.get(globalIndex);
            if (!(slot instanceof FilterableSlot filterableSlot)) continue;
            filterableSlot.installFilter(declared);
            installed = true;
        }
        return installed;
    }

    @Override
    public void clicked(int slotIndex, int buttonNum, @Nonnull ContainerInput input, @Nonnull Player player) {
        if (input == ContainerInput.SWAP
                && (Inventory.isHotbarSlot(buttonNum) || buttonNum == Inventory.SLOT_OFFHAND)
                && slotIndex >= 0 && slotIndex < slots.size()
                && slots.get(slotIndex) instanceof MenuFilteredResourceHandlerSlot target
                && !target.canSwapWithHotbar(player.getInventory().getItem(buttonNum))) {
            return;
        }
        super.clicked(slotIndex, buttonNum, input, player);
    }


    @Override
    public @Nonnull ItemStack quickMoveStack(@Nonnull Player player, int slotIndex) {
        if (slotIndex < 0 || slotIndex >= slots.size()) return ItemStack.EMPTY;

        Slot sourceSlot = slots.get(slotIndex);
        if (sourceSlot == null || !sourceSlot.hasItem()) return ItemStack.EMPTY;

        ItemStack sourceStack = sourceSlot.getItem();
        if (sourceSlot instanceof MenuFilteredResourceHandlerSlot filtered && !filtered.supportsDirectSet()) {
            return quickMoveFromHandler(filtered, sourceStack, player);
        }
        ItemStack copied = sourceStack.copy();

        SlotLayout.ContainerEntry primaryEntry = layout.findContainer(layout.primaryContainerId());
        int primaryStart = -1;
        int primaryEnd = -1;
        if (primaryEntry != null
                && !ContainerBindType.isPlayer(primaryEntry.bindType())
                && primaryEntry.capacity() > 0) {
            primaryStart = primaryEntry.baseIndex();
            primaryEnd = primaryStart + primaryEntry.capacity();
        }

        boolean moved;
        if (isPlayerSlot(slotIndex)) {
            if (primaryStart >= 0 && primaryEnd > primaryStart) {
                moved = moveItemStackTo(sourceStack, primaryStart, primaryEnd, false);
            } else {
                moved = customSlotCount > 0 && moveItemStackTo(sourceStack, 0, customSlotCount, false);
            }
        } else if (primaryStart >= 0 && slotIndex >= primaryStart && slotIndex < primaryEnd) {
            moved = hasPlayerPool() && moveItemStackTo(sourceStack, playerSlotStart, playerSlotEnd, true);
        } else {
            moved = hasPlayerPool() && moveItemStackTo(sourceStack, playerSlotStart, playerSlotEnd, true);
        }

        if (!moved) return ItemStack.EMPTY;

        if (sourceStack.isEmpty()) {
            sourceSlot.set(ItemStack.EMPTY);
        } else {
            sourceSlot.setChanged();
        }

        if (sourceStack.getCount() == copied.getCount()) {
            return ItemStack.EMPTY;
        }

        sourceSlot.onTake(player, sourceStack);
        return copied;
    }

    private ItemStack quickMoveFromHandler(MenuFilteredResourceHandlerSlot source, ItemStack original, Player player) {
        if (!hasPlayerPool()) return ItemStack.EMPTY;

        PlayerInventoryWrapper inventory = PlayerInventoryWrapper.of(playerInventory);
        ItemResource resource = ItemResource.of(original);
        try (Transaction transaction = Transaction.openRoot()) {
            int space;
            try (Transaction check = Transaction.open(transaction)) {
                space = insertIntoPlayerPool(inventory, original, resource, original.getCount(), check);
            }
            if (space == 0) return ItemStack.EMPTY;

            int moved = source.getResourceHandler().extract(source.getSlotIndex(), resource, space, transaction);
            if (moved == 0 || insertIntoPlayerPool(inventory, original, resource, moved, transaction) != moved) {
                return ItemStack.EMPTY;
            }
            transaction.commit();
        }
        source.onTake(player, source.getItem());
        return original;
    }

    private int insertIntoPlayerPool(PlayerInventoryWrapper inventory, ItemStack stack, ItemResource resource,
                                     int amount, TransactionContext transaction) {
        int inserted = 0;
        // 和原版一样从末槽开始，先合并同种堆叠，再使用一个允许放入的空槽。
        if (stack.isStackable()) {
            for (int index = playerSlotEnd - 1; index >= playerSlotStart && inserted < amount; index--) {
                Slot slot = slots.get(index);
                ItemStack existing = slot.getItem();
                if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, stack)) {
                    inserted += inventory.insert(slot.getContainerSlot(), resource, amount - inserted, transaction);
                }
            }
        }
        for (int index = playerSlotEnd - 1; index >= playerSlotStart && inserted < amount; index--) {
            Slot slot = slots.get(index);
            if (!slot.hasItem() && slot.mayPlace(stack)) {
                return inserted + inventory.insert(slot.getContainerSlot(), resource, amount - inserted, transaction);
            }
        }
        return inserted;
    }


    private boolean isPlayerSlot(int slotIndex) {
        return hasPlayerPool() && slotIndex >= playerSlotStart && slotIndex < playerSlotEnd;
    }

    private boolean hasPlayerPool() {
        return playerSlotStart >= 0 && playerSlotEnd > playerSlotStart;
    }

    @Override
    public boolean stillValid(@Nonnull Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) return true;
        if (owner != null && owner != serverPlayer) return false;
        for (ContainerDataSource source : activeSources) {
            if (!source.stillValid(serverPlayer)) return false;
        }
        return true;
    }

    @Override
    public void removed(@Nonnull Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer serverPlayer) {
            for (ContainerDataSource source : activeSources) {
                source.onClose(serverPlayer);
            }
        }
    }

    public record ContainerSlotRef(int localSlotIndex, int globalSlotIndex) {
    }

    /**
     * UI 槽位，支持禁用/隐藏/尺寸控制。
     */
    public static class UiSlot extends Slot {
        private boolean uiDisabled = false;
        private boolean uiHidden = false;
        private int uiSlotWidth = 16;
        private int uiSlotHeight = 16;

        public UiSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y, Slot.Section.CONTAINER);
        }

        @Override
        public boolean mayPlace(@Nonnull ItemStack stack) {
            if (uiDisabled) return false;
            return super.mayPlace(stack);
        }

        @Override
        public boolean mayPickup(@Nonnull Player player) {
            if (uiDisabled) return false;
            return super.mayPickup(player);
        }

        public int getUiSlotSize() {
            return Math.max(uiSlotWidth, uiSlotHeight);
        }

        public void setUiSlotSize(int uiSlotSize) {
            setUiSlotBounds(uiSlotSize, uiSlotSize);
        }

        public int getUiSlotWidth() {
            return uiSlotWidth;
        }

        public int getUiSlotHeight() {
            return uiSlotHeight;
        }

        public boolean isUiDisabled() {
            return uiDisabled;
        }

        public void setUiDisabled(boolean uiDisabled) {
            this.uiDisabled = uiDisabled;
        }

        public boolean isUiHidden() {
            return uiHidden;
        }

        public void setUiHidden(boolean uiHidden) {
            this.uiHidden = uiHidden;
        }

        public void setUiSlotBounds(int uiSlotWidth, int uiSlotHeight) {
            this.uiSlotWidth = Math.max(1, uiSlotWidth);
            this.uiSlotHeight = Math.max(1, uiSlotHeight);
        }
    }
}
