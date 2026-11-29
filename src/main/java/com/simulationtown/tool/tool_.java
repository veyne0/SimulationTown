package com.simulationtown.tool;

import com.simulationtown.Agriculture.agriculture_block_entity;
import com.simulationtown.industry.industry_block_entity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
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
    private static Set<UUID> player_xuanqu=new HashSet<>();

    public static void start_xuanqu(UUID uuid){
        player_xuanqu.add(uuid);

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
            BlockPos pos1_=pos1.get(playerId);
            BlockPos pos2_=pos2.get(playerId);
            player_xuanqu.remove(event.getEntity().getUUID());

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
