package com.simulationtown.AI;

import com.buildlib.BuildLib;
import com.simulationtown.Agriculture.agriculture_block_entity;
import com.simulationtown.NPC.NPC;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.EnumSet;

public class farmer_goal extends Goal {
    NPC npc;
    BlockPos w_pos;
    BlockPos f_pos;
    int f_time;
    int f_wait_time=20;

    public farmer_goal(NPC npc) {
        this.npc = npc;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));

    }

    @Override
    public boolean canUse() {
        if (npc.getJobSynced().equals("farmer")) {
            if (find_farmland() != null) {
                this.f_pos = find_farmland();
                return true;

            }
            if (find_crop() != null) {
                this.w_pos = find_crop();
                return true;
            }
            if(!find_seed() &&npc.guanliblock_pos!=null){return  true;}

        }

        return false;
    }

    public BlockPos find_crop() {
        if (this.npc == null) return null;
        if (npc.guanliblock_pos == null) {

            return null;
        }
        BlockEntity be = npc.level().getBlockEntity(npc.guanliblock_pos);
        if (be instanceof agriculture_block_entity abe) {
            if (abe.a_work_pos_first == null && abe.a_work_pos_end == null) return null;
            for (BlockPos pos : BlockPos.betweenClosed(abe.a_work_pos_first, abe.a_work_pos_end)) {
                if (npc.level().isLoaded(pos) && npc.level().getBlockState(pos).is((BlockTags.CROPS))) {
                    if (npc.level().getBlockState(pos).getBlock() instanceof CropBlock crop) {
                        if (crop.isMaxAge(npc.level().getBlockState(pos))) {

                            return pos.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    public BlockPos find_farmland() {
        if (this.npc == null) return null;
        if (npc.guanliblock_pos == null) {

            return null;
        }
        BlockEntity be = npc.level().getBlockEntity(npc.guanliblock_pos);
        if (be instanceof agriculture_block_entity abe) {
            if (abe.a_work_pos_first == null && abe.a_work_pos_end == null) return null;
            for (BlockPos pos : BlockPos.betweenClosed(abe.a_work_pos_first, abe.a_work_pos_end)) {
                if (npc.level().isLoaded(pos) && npc.level().getBlockState(pos).is((Blocks.FARMLAND))) {

                    if (npc.level().isEmptyBlock(pos.immutable().above())) {
                        return pos.immutable();
                    }

                }
            }
        }
        return null;


    }

    @Override
    public void start() {

        if (w_pos != null&&f_pos==null) {
            if (!npc.blockPosition().closerThan(w_pos, 3.0D)) {
                npc.getNavigation().moveTo(w_pos.getX(), w_pos.getY(), w_pos.getZ(), 1.0D);
            }
        }
        if (f_pos != null) {
            if (!npc.blockPosition().closerThan(f_pos, 1D)) {
                npc.getNavigation().moveTo(f_pos.getX(), f_pos.getY(), f_pos.getZ(), 1D);
            }
        }
        if(!find_seed()){
            if (!npc.blockPosition().closerThan(npc.guanliblock_pos, 1D)) {
                npc.getNavigation().moveTo(npc.guanliblock_pos.getX(), npc.guanliblock_pos.getY(), npc.guanliblock_pos.getZ(), 1D);
            }
        }



    }

    @Override
    public void tick() {
        if (this.f_pos == null&&this.w_pos==null) {
            return;
        }

        if (this.w_pos==null&&this.f_pos != null) {
            f_time++;
            if (f_time >=f_wait_time) {
                if (!npc.blockPosition().closerThan(f_pos, 1D)) {
                    npc.getNavigation().moveTo(f_pos.getX(), f_pos.getY(), f_pos.getZ(), 1D);
                }
                if (find_seed()) {
                    if (!npc.level().isClientSide && npc.tickCount % 10 == 0) {
                        npc.swing(InteractionHand.MAIN_HAND);
                    }
                    if (npc.level() instanceof ServerLevel serverLevel) {
                        serverLevel.getChunkSource().broadcastAndSend(npc,
                                new ClientboundAnimatePacket(npc, ClientboundAnimatePacket.SWING_MAIN_HAND));
                    }


                    npc.getLookControl().setLookAt(f_pos.getX(), f_pos.getY(), f_pos.getZ());
                    npc.level().setBlockAndUpdate(f_pos.above(), Blocks.WHEAT.defaultBlockState());
                    remove_seed();
                    this.f_pos = null;
                    f_time=0;
                }


            }

        }
        if(this.f_pos==null&&this.w_pos!=null) {
            if(find_crop()!=null){
                this.w_pos = find_crop();
                npc.getLookControl().setLookAt(w_pos.getX(), w_pos.getY(), w_pos.getZ());
                if (this.w_pos != null && f_pos== null) {
                    if (!npc.blockPosition().closerThan(w_pos, 3.0D) && npc.getNavigation().isDone()) {
                        npc.getNavigation().moveTo(w_pos.getX(), w_pos.getY(), w_pos.getZ(), 1.0D);
                    }
                }
                if (npc.blockPosition().closerThan(w_pos, 3.0D)) {
                    if (!npc.getNavigation().isDone()) {
                        npc.getNavigation().stop();
                    }

                    if (!npc.level().isClientSide && npc.tickCount % 10 == 0) {
                        npc.swing(InteractionHand.MAIN_HAND);
                    }
                    if (npc.level() instanceof ServerLevel serverLevel) {
                        serverLevel.getChunkSource().broadcastAndSend(npc,
                                new ClientboundAnimatePacket(npc, ClientboundAnimatePacket.SWING_MAIN_HAND));
                    }
                    f_time++;
                    if (f_time >f_wait_time) {
                        if (npc.level().isClientSide) return;
                        npc.level().destroyBlock(w_pos, true);
                        this.w_pos = null;
                        f_time=0;
                    }
                }
            }

        }



    }




    @Override
    public boolean canContinueToUse(){
        if(this.f_pos!=null){
            return  true;
        } else if(this.w_pos!=null){
            if(npc.blockPosition().closerThan(this.w_pos,3.0D)){
                return true;
            }
            return true;
        }

        if(!npc.getNavigation().isDone()){
            return  true;
        }
        return false;

    }
    @Override
    public void stop(){
        this.w_pos=null;
        npc.getNavigation().stop();
        f_time=0;
    }

    public void remove_seed(){
        int slot;
        for (int i =0;i <npc.inventory.getContainerSize();i++){
            ItemStack is =npc.inventory.getItem(i);
            if(!is.isEmpty()){
                if (npc.inventory.getItem(i).is(Items.WHEAT_SEEDS)){
                    slot =i;
                    npc.inventory.removeItem(slot,1);
                    return;
                }
            }
        }

    }
    public boolean find_seed(){
        int slot;
        if(this.npc.getJobSynced().equals("farmer")){
            for (int i =0;i <npc.inventory.getContainerSize();i++){
                ItemStack is =npc.inventory.getItem(i);
                if(!is.isEmpty()){
                    if (npc.inventory.getItem(i).is(Items.WHEAT_SEEDS)){
                        npc.need="已满足工作需求";

                        return  true;
                    }
                }
            }
        }
        npc.need="需要小麦种子，才能工作";
        return false;
    }


}
