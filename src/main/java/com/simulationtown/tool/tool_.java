package com.simulationtown.tool;

import com.simulationtown.Agriculture.agriculture_block_entity;
import com.simulationtown.industry.industry_block_entity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.NotNull;

import java.util.*;

@EventBusSubscriber(modid = "simulation_town")
public  class tool_ {
    public static Map<UUID, BlockPos> pos1 =new HashMap<>();
    public static Map<UUID, BlockPos> pos2=new HashMap<>();
    /** 选区模式中玩家的管理方块坐标 (ALT 确认时把两点写回这里指向的方块) */
    public static Map<UUID, BlockPos> manager_pos = new HashMap<>();
    private static Set<UUID> player_xuanqu=new HashSet<>();

    public static void start_xuanqu(UUID uuid){
        player_xuanqu.add(uuid);

    }

    /** 进入选区模式 (GUI 调用, 顺手把当前状态推给客户端画线框) */
    public static void start_xuanqu(ServerPlayer sp) {
        start_xuanqu(sp.getUUID());
        sendState(sp);
    }

    /** 进入选区模式 + 记住管理方块 (建筑界面「设置工作范围」直达入口, ALT 确认时用) */
    public static void start_xuanqu(ServerPlayer sp, BlockPos managerPos) {
        manager_pos.put(sp.getUUID(), managerPos);
        start_xuanqu(sp);
    }

    /** 把当前选区状态 (模式 + 两点) 全量推给客户端 (tool_render 画线框用) */
    public static void sendState(ServerPlayer sp) {
        UUID id = sp.getUUID();
        sp.connection.send(new tool_payload.SelState(
                jianyan(id), pos1.get(id), pos2.get(id)));
    }

    /** 确定选区: 两点齐了 → 写进管理方块 (set_pos) 并退出选区模式. 两点不齐返回 false */
    public static boolean confirm(ServerPlayer sp, Level level, BlockPos managerPos) {
        UUID id = sp.getUUID();
        if (!pos1.containsKey(id) || !pos2.containsKey(id)) return false;
        set_pos(level, managerPos, id, sp);   // 写入 + 清暂存两点
        player_xuanqu.remove(id);             // 退出选区模式
        manager_pos.remove(id);               // 会话结束
        sendState(sp);                        // 通知客户端 (线框消失)
        return true;
    }

    /** ALT 键确认选区 (C2S). 管理方块坐标从 manager_pos 取, 反馈走聊天栏 */
    public static void confirmFromKey(ServerPlayer sp) {
        UUID id = sp.getUUID();
        if (!jianyan(id)) return;
        BlockPos mgr = manager_pos.get(id);
        if (mgr == null) {
            sp.displayClientMessage(Component.literal(
                    "没有待设置的建筑，从建筑界面重新进入").withStyle(net.minecraft.ChatFormatting.RED), false);
            return;
        }
        if (!pos1.containsKey(id) && !pos2.containsKey(id)) {
            sp.displayClientMessage(Component.literal(
                    "还没选区：左键/右键各选一个角，再按 ALT 确定").withStyle(net.minecraft.ChatFormatting.RED), false);
            return;
        }
        if (confirm(sp, sp.level(), mgr)) {
            sp.displayClientMessage(Component.literal(
                    "选区已确定并保存 (ALT)").withStyle(net.minecraft.ChatFormatting.GREEN), false);
        } else {
            sp.displayClientMessage(Component.literal(
                    "还差一个点：左键/右键各选一个角，再按 ALT 确定").withStyle(net.minecraft.ChatFormatting.RED), false);
        }
    }

    /** 空气选点 (客户端对 miss 点击上报, C2S). 逻辑与方块点击一致 */
    public static void onAirSelect(ServerPlayer sp, BlockPos p, boolean left) {
        UUID id = sp.getUUID();
        if (!jianyan(id)) return;
        if (left) {
            pos1.put(id, p);
            sp.displayClientMessage(Component.literal(
                    "第一个点已选择(空气): " + p.toShortString()), false);
        } else {
            if (!pos1.containsKey(id)) {
                sp.displayClientMessage(Component.literal(
                        "先选第一个点: " + p.toShortString()), false);
                return;
            }
            pos2.put(id, p);
            sp.displayClientMessage(Component.literal(
                    "第2个点已选择(空气): " + p.toShortString()), false);
        }
        sendState(sp);   // 推给客户端实时画线框 (选完不退出, 可反复改选, 回界面点「确定选区」)
    }

    public static boolean jianyan(UUID uuid){
        return player_xuanqu.contains(uuid);
    }



    @SubscribeEvent
    public static void onLeftclick(PlayerInteractEvent.LeftClickBlock event){
        if (!jianyan(event.getEntity().getUUID())){
            return;
        }
        if(!event.getLevel().isClientSide()){
            UUID playerId = event.getEntity().getUUID();
            BlockPos click1 = event.getPos();

            pos1.put(playerId, click1);
            event.getEntity().displayClientMessage(
                    net.minecraft.network.chat.Component.literal("第一个点已选择: " + click1.toShortString()),
                    false
            );

            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer sp) {
                sendState(sp);   // 推给客户端实时画线框
            }
        }
    }
    @SubscribeEvent
    public static void onRigthclick(PlayerInteractEvent.RightClickBlock event){
        if (!jianyan(event.getEntity().getUUID())){
            return;
        }
        if(!event.getLevel().isClientSide()){

            UUID playerId = event.getEntity().getUUID();
            BlockPos click2 = event.getPos();
            if(!pos1.containsKey(playerId)){
                event.getEntity().displayClientMessage(
                        net.minecraft.network.chat.Component.literal("先选第一个点: " + click2.toShortString()),
                        false);
                return;
            }

            pos2.put(playerId, click2);
            event.getEntity().displayClientMessage(
                    net.minecraft.network.chat.Component.literal("第2个点已选择: " + click2.toShortString()),
                    false
            );
            event.setCanceled(true);
            // 不再自动退出选区: 可反复改选 (实时看线框), 回界面点「确定选区」定案
            if (event.getEntity() instanceof ServerPlayer sp) {
                sendState(sp);
            }

    }

}

    public static void set_pos(Level level , BlockPos pos , UUID playerId, Player player){
        BlockEntity be = level.getBlockEntity(pos);
        if(be instanceof industry_block_entity ibe){
            if(pos1.containsKey(playerId) &&pos2.containsKey(playerId)){
                ibe.set_i_work_pos_first(pos1.get(playerId));
                ibe.set_i_work_pos_end(pos2.get(playerId));
                pos1.remove(playerId);
                pos2.remove(playerId);
                player.displayClientMessage(Component.literal(ibe.getBuildingId()+ "工作范围已保存"), true);
            }

        }
        if(be instanceof agriculture_block_entity abe){
            if(pos1.containsKey(playerId) &&pos2.containsKey(playerId)){
                abe.set_a_work_pos_first(pos1.get(playerId));
                abe.set_a_work_pos_end(pos2.get(playerId));
                pos1.remove(playerId);
                pos2.remove(playerId);
                player.displayClientMessage(Component.literal( abe.getBuildingId()+"工作范围已保存"), true);
            }


        }

    }

}
