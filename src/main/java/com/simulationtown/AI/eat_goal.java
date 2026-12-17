package com.simulationtown.AI;

import com.simulationtown.NPC.NPC;
import com.simulationtown.special.special_block_entity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.EnumSet;

public class eat_goal extends Goal{
    public NPC npc ;
    public eat_goal(NPC npc){
        this.npc =npc ;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE,Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse(){
        if(NPC.Restaurant_pos!=null && this.npc.get_hunger()<=6) return true;
        return false;
    }
    @Override
    public boolean canContinueToUse() {
        if(!npc.level().isDay()) return false;
        if(get_pos(npc.level())==null) return false;
        if(npc.get_hunger()<=20) return true;
        return false;
    }
    @Override
    public void start() {
        if (get_pos(npc.level())==null)return;

        npc.getNavigation().moveTo(get_pos(npc.level()).getX() + 0.5, get_pos(npc.level()).getY(), get_pos(npc.level()).getZ() + 0.5, 1.0D);
    }
    @Override
    public void stop() {
        npc.getNavigation().stop();
    }
    @Override
    public void tick() {
        if(get_pos(npc.level())!=null){
            if(!npc.blockPosition().closerThan(get_pos(npc.level()),3.0D)&& npc.getNavigation().isDone()){
                npc.getNavigation().moveTo(get_pos(npc.level()).getX() + 0.5, get_pos(npc.level()).getY(), get_pos(npc.level()).getZ() + 0.5, 1.0D);
            }
            if(npc.tickCount%100==0){
                npc.set_hunger(npc.get_hunger()+1);
            }
        }

    }
    public BlockPos get_pos(Level level){
        if(NPC.get_Restaurant_pos()==null)return null;
        else{
            return NPC.get_Restaurant_pos();
        }
    }



}
