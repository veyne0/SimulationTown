package com.simulationtown.AI;

import com.simulationtown.Agriculture.agriculture_block_entity;
import com.simulationtown.NPC.NPC;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BlockEntity;

public class farmer_goal extends Goal {
    NPC npc ;
    BlockPos w_pos ;
    public farmer_goal(NPC npc ){
        this.npc =npc;
    }

    @Override
    public boolean canUse(){
        if(npc.getJobSynced().equals("farmer")) {
            return  true;
        }
        return false;
    }
    public BlockPos find_crop(){
        if(this.npc==null) return null;
        if(npc.guanliblock_pos==null) return null;
        BlockEntity be =npc.level().getBlockEntity(npc.guanliblock_pos);
        if(be instanceof  agriculture_block_entity abe){
            if(abe.a_work_pos_first ==null && abe.a_work_pos_end==null) return null;
            for(BlockPos pos :BlockPos.betweenClosed(abe.a_work_pos_first,abe.a_work_pos_end)){
                if(npc.level().isLoaded(pos) && npc.level().getBlockState(pos).is((BlockTags.CROPS))){
                    if(npc.level().getBlockState(pos).getBlock() instanceof CropBlock crop  ){
                        if(crop.isMaxAge(npc.level().getBlockState(pos))){

                            return pos.immutable();
                        }
                    }
                }
            }
        }
        return  null;



    }
    @Override
    public void start(){
        if(find_crop()==null)return;


        if(!npc.blockPosition().closerThan(find_crop(),3.0D)){
            npc.getNavigation().moveTo(find_crop().getX(), find_crop().getY(), find_crop().getZ(),1.0D);
        }
    }
    @Override
    public void tick(){
        if(this.w_pos==null){
            this.w_pos=find_crop();

        }

        if (this.w_pos ==null) return;


        npc.getLookControl().setLookAt(w_pos.getX(), w_pos.getY(), w_pos.getZ());
        if(this.w_pos!=null){
            if (!npc.blockPosition().closerThan(w_pos, 3.0D)&& npc.getNavigation().isDone()){
                npc.getNavigation().moveTo(w_pos.getX(), w_pos.getY(), w_pos.getZ(),1.0D);
            }
        }
        if (npc.blockPosition().closerThan(w_pos, 3.0D)) {
            if (!npc.getNavigation().isDone()) {
                npc.getNavigation().stop();
            }

            if(!npc.level().isClientSide && npc.tickCount %20 ==0) {
                npc.swing(InteractionHand.MAIN_HAND);
            }
            if (npc.tickCount % 20 == 0) {
                if(npc.level().isClientSide) return;
                npc.level().destroyBlock(w_pos, true);

                this.w_pos = null;
            }
            }






}

    @Override
    public boolean canContinueToUse(){
        if(find_crop()==null) return false;
        if(find_crop()!=null){
            return true;
        }
        if(!npc.getNavigation().isDone()){
            return  true;
        }
        if(npc.blockPosition().closerThan(find_crop(),3.0D)){
            return true;
        }
        return false;

    }
    @Override
    public void stop(){
        this.w_pos=null;
        npc.getNavigation().stop();
    }

}