package com.simulationtown.AI;

import com.simulationtown.NPC.NPC;
import com.simulationtown.special.special_block_entity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.EnumSet;

public class shopper_goal extends Goal {
    public NPC npc ;
    public shopper_goal(NPC npc){
        this.npc =npc ;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE,Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse(){
        if(this.npc.guanliblock_pos==null) return false;
        if(this.npc.getJobSynced()==null) return false;
        if (this.npc.getJobSynced().equals("SHOPER") && npc.level().isDay()){
            return true;
        }

        return false;
    }
    @Override
    public boolean canContinueToUse() {
        if(npc.getJobSynced()==null)return false;
        if(this.npc.guanliblock_pos==null) return false;
        if(!npc.level().isDay()) return false;
        if(get_pos(npc.level())==null) return false;
        return npc.getJobSynced().equals("SHOPER") ;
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
        }

    }


    public BlockPos get_pos(Level level){
        if(npc.guanliblock_pos==null)return null;
        BlockEntity be =level.getBlockEntity(npc.guanliblock_pos);
        if(be instanceof special_block_entity sbe){
            return sbe.getBindPos();
        }
        return null;
    }


}
