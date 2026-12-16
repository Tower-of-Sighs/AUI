package com.sighs.apricityui.container.datasource;

import com.sighs.apricityui.container.filter.FilterUtil;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler;
import net.neoforged.neoforge.transfer.item.ResourceHandlerSlot;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/** 使用 NeoForge 26.3 Transfer API 的可安装过滤槽位。 */
public final class MenuFilteredResourceHandlerSlot extends ResourceHandlerSlot implements FilterableSlot {
    private FilterUtil filter;

    MenuFilteredResourceHandlerSlot(ResourceHandler<ItemResource> handler,
                                    int index,
                                    int x,
                                    int y,
                                    FilterUtil filter) {
        super(handler, (slot, resource, amount) -> setStack(handler, slot, resource, amount), index, x, y, Slot.Section.CONTAINER);
        this.filter = filter;
    }

    private static void setStack(ResourceHandler<ItemResource> handler, int slot, ItemResource resource, int amount) {
        if (handler instanceof ItemStacksResourceHandler stacks) {
            stacks.set(slot, resource, amount);
            return;
        }

        try (Transaction transaction = Transaction.openRoot()) {
            if (!changeStack(handler, slot, resource, amount, transaction)) {
                throw new IllegalStateException("Unable to replace resource handler slot " + slot);
            }
            transaction.commit();
        }
    }

    /** 模拟和实际写入共用对整组替换、同种物品增减的判断。 */
    private static boolean changeStack(ResourceHandler<ItemResource> handler, int slot, ItemResource resource,
                                       int amount, TransactionContext transaction) {
        ItemResource existing = handler.getResource(slot);
        int current = handler.getAmountAsInt(slot);
        if (existing.equals(resource)) {
            if (current == amount) return true;
            if (amount > current) {
                int added = amount - current;
                return handler.insert(slot, resource, added, transaction) == added;
            }
            int removed = current - amount;
            return handler.extract(slot, existing, removed, transaction) == removed;
        }
        if (!existing.isEmpty() && current > 0
                && handler.extract(slot, existing, current, transaction) != current) {
            return false;
        }
        return resource.isEmpty() || amount == 0
                || handler.insert(slot, resource, amount, transaction) == amount;
    }

    public boolean supportsDirectSet() {
        return getResourceHandler() instanceof ItemStacksResourceHandler;
    }

    private boolean canSetExact(ItemResource resource, int amount) {
        try (Transaction transaction = Transaction.openRoot()) {
            return changeStack(getResourceHandler(), getSlotIndex(), resource, amount, transaction);
        }
    }

    /** 在原版改写快捷栏前检查拆分后的实际写入量。 */
    public boolean canSwapWithHotbar(ItemStack stack) {
        if (supportsDirectSet()) return true;
        if (stack.isEmpty()) return canSetExact(ItemResource.EMPTY, 0);
        int target = Math.min(stack.getCount(), getMaxStackSize(stack));
        return target > 0 && canSetExact(ItemResource.of(stack), target);
    }

    @Override
    public void installFilter(FilterUtil filter) {
        this.filter = this.filter == null ? filter : this.filter.and(filter);
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        FilterUtil current = filter;
        if ((current != null && !current.test(stack)) || !super.mayPlace(stack)) return false;
        if (supportsDirectSet()) return true;

        ItemStack existing = getItem();
        if (existing.isEmpty() || ItemStack.isSameItemSameComponents(existing, stack)) return true;
        int target = Math.min(stack.getCount(), getMaxStackSize(stack));
        return target > 0 && canSetExact(ItemResource.of(stack), target);
    }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        int capacity = super.getMaxStackSize(stack);
        if (capacity <= 0 || stack.isEmpty() || supportsDirectSet()) return capacity;

        ResourceHandler<ItemResource> handler = getResourceHandler();
        int slot = getSlotIndex();
        ItemResource incoming = ItemResource.of(stack);
        ItemResource existing = handler.getResource(slot);
        int current = handler.getAmountAsInt(slot);
        try (Transaction transaction = Transaction.openRoot()) {
            if (existing.equals(incoming)) {
                if (current >= capacity) return capacity;
                return current + handler.insert(slot, incoming, capacity - current, transaction);
            }
            if (!existing.isEmpty() && current > 0
                    && handler.extract(slot, existing, current, transaction) != current) {
                return 0;
            }
            return handler.insert(slot, incoming, capacity, transaction);
        }
    }

    @Override
    public ItemStack safeInsert(ItemStack stack, int amount) {
        if (supportsDirectSet()) return super.safeInsert(stack, amount);
        if (amount <= 0 || stack.isEmpty() || !mayPlace(stack)) return stack;

        ItemStack existing = getItem();
        if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) return stack;
        ResourceHandler<ItemResource> handler = getResourceHandler();
        int slot = getSlotIndex();
        ItemResource incoming = ItemResource.of(stack);
        int room = handler.getCapacityAsInt(slot, incoming) - existing.getCount();
        int requested = Math.min(Math.min(amount, stack.getCount()), room);
        if (requested <= 0) return stack;

        try (Transaction transaction = Transaction.openRoot()) {
            int inserted = handler.insert(slot, incoming, requested, transaction);
            if (inserted > 0) {
                transaction.commit();
                stack.shrink(inserted);
            }
        }
        getItem();
        return stack;
    }

    @Override
    public ItemStack remove(int amount) {
        if (supportsDirectSet()) return super.remove(amount);
        if (amount <= 0) return ItemStack.EMPTY;

        ResourceHandler<ItemResource> handler = getResourceHandler();
        int slot = getSlotIndex();
        ItemResource existing = handler.getResource(slot);
        if (existing.isEmpty()) return ItemStack.EMPTY;
        try (Transaction transaction = Transaction.openRoot()) {
            int extracted = handler.extract(slot, existing, amount, transaction);
            if (extracted <= 0) return ItemStack.EMPTY;
            transaction.commit();
            getItem();
            return existing.toStack(extracted);
        }
    }
}
