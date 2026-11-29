package com.simulationtown.buildlib.npc;

import com.buildlib.BuildLib;
import com.simulationtown.NPC.NPC;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * NPC 物品传输工具 (SimulationTown 专属).
 *
 * <h2>给代码用的两种传料方式</h2>
 * <ul>
 *   <li>{@link #giveToNpc} — 把一摞物品塞进 NPC 背包 (返回放不下的余量)</li>
 *   <li>{@link #takeFromPlayer} — 从玩家背包扣指定物品 N 个塞给 NPC (雇佣时自动发料用)</li>
 * </ul>
 * 玩家手动传料走右键 NPC 的箱子 GUI (shift-click), 不经过这里.
 */
public final class NpcItemTransfer {

    private NpcItemTransfer() {}

    /**
     * 把一摞物品塞进 NPC 背包 (自动堆叠/找空位).
     *
     * @return 放不下的余量 (全塞下了就是 EMPTY, 由调用方决定丢地上还是退回)
     */
    public static ItemStack giveToNpc(NPC npc, ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack rest = npc.getNpcInventory().addItem(stack);
        if (!rest.isEmpty()) {
            BuildLib.LOGGER.debug("[NPC物品] {} 背包放不下 {} x{}, 余量退回",
                npc.getName().getString(), stack.getItem(), stack.getCount() - rest.getCount());
        }
        return rest;
    }

    /**
     * 从玩家背包 (主 36 格) 扣最多 amount 个指定物品, 塞进 NPC 背包.
     *
     * @return 实际转移的数量 (玩家料不够/NPC 背包装不下时小于 amount)
     */
    public static int takeFromPlayer(ServerPlayer player, NPC npc, Item item, int amount) {
        if (amount <= 0) return 0;
        int transferred = 0;
        var inv = player.getInventory();
        for (int slot = 0; slot < 36 && transferred < amount; slot++) {   // 0-35 = 主背包
            ItemStack stack = inv.getItem(slot);
            if (!stack.is(item)) continue;

            int take = Math.min(amount - transferred, stack.getCount());
            ItemStack one = stack.copy();
            one.setCount(take);
            inv.removeItem(slot, take);

            ItemStack rest = giveToNpc(npc, one);
            int landed = take - rest.getCount();
            transferred += landed;
            if (!rest.isEmpty()) {
                // NPC 背包满了: 余量塞回玩家原槽位, 停止
                ItemStack back = rest.copy();
                inv.placeItemBackInInventory(back);
                break;
            }
        }
        return transferred;
    }
}
