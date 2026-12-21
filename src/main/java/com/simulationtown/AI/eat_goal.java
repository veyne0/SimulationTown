package com.simulationtown.AI;

import com.simulationtown.NPC.NPC;

import com.simulationtown.towncenter.centerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;


import java.util.EnumSet;

public class eat_goal extends Goal{
    public NPC npc ;
    public BlockPos pos;
    int count;
    public eat_goal(NPC npc){
        this.npc =npc ;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE,Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse(){
        if(get_pos(npc.level())!=null){
            pos=get_pos(npc.level());
        }
        if(pos!=null && this.npc.get_hunger()<=6) {
            npc.need="需要吃饭";
            return true;
        }
        return false;
    }
    @Override
    public boolean canContinueToUse() {
        if(!npc.level().isDay()) return false;
        if(get_pos(npc.level())==null) return false;
        if(npc.get_hunger()<20) return true;
        return false;
    }
    @Override
    public void start() {
        if (get_pos(npc.level())==null)return;

        npc.getNavigation().moveTo(get_pos(npc.level()).getX() , get_pos(npc.level()).getY()+0.5, get_pos(npc.level()).getZ() , 1.0D);
    }
    @Override
    public void stop() {
        npc.getNavigation().stop();
        npc.need="";
    }
    @Override
    public void tick() {
        if(get_pos(npc.level())!=null){
            if(!npc.blockPosition().closerThan(pos,3.0D)&& npc.getNavigation().isDone()){
                npc.getNavigation().moveTo(pos.getX() ,pos.getY()+0.5, pos.getZ() , 1.0D);
            }
            count++;
            if(count==40){
                npc.set_hunger(npc.get_hunger()+1);
                count=0;
            }
        }

    }
    public BlockPos get_pos(Level level){
        if(npc.town_pos==null){return null;}
        if(npc.level().getBlockEntity(npc.town_pos) instanceof centerBlockEntity ce){
            if(ce.Restaurant_pos==null) {
                return null;
            }
            else{
                return  ce.Restaurant_pos;
            }
        }
        return  null;

    }



}
