package com.simulationtown.NPC;

import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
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


        }
    }
}
