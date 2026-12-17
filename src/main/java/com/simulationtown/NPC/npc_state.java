package com.simulationtown.NPC;

import com.simulationtown.towncenter.centerBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;


@EventBusSubscriber(modid="simulation_town")
public class npc_state {
    @SubscribeEvent
    public static void onLevelTick(EntityTickEvent.Post event){

        if(event.getEntity() instanceof NPC npc ){
            if(npc.tickCount %40==0){
                if(npc.level().isClientSide) return;
                if(npc.level().isDay() && !npc.getJobSynced().isEmpty()){
                    npc.set_npc_state("工作中");
                }
                if(npc.level().isDay() &&npc.getJobSynced().isEmpty()){
                    npc.set_npc_state("无工作 空闲");
                }
                if(!npc.level().isDay() && !npc.getJobSynced().isEmpty()){
                    npc.set_npc_state("空闲");
                }
                if(!npc.level().isDay()&&npc.getJobSynced().isEmpty()){
                    npc.set_npc_state("空闲");

                }
            }
            if(npc.getJobSynced()!=null){
                if(npc.getJobSynced().isEmpty()){
                    if(npc.tickCount%1200==0){
                        npc.set_hunger(npc.get_hunger()-1);

                    }

                }else{
                    if(npc.tickCount%800==0){
                        npc.set_hunger(npc.get_hunger()-1);
                    }
                }
            }


        }
    }
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event){
        if(event.getEntity() instanceof NPC npc&& npc.level() instanceof ServerLevel serverLevel){
            var source=event.getSource();
            String reason = source.getLocalizedDeathMessage(npc).getString();
            for (ServerPlayer player : serverLevel.getServer().getPlayerList().getPlayers()){
                player.sendSystemMessage(Component.literal(reason));
            }
            if(npc.get_npc_town_pos()!=null){
                BlockEntity be =npc.level().getBlockEntity(npc.get_npc_town_pos());
                if(be instanceof centerBlockEntity cbe){
                    cbe.remove_now_resident();
                }
            }



        }

    }

}
