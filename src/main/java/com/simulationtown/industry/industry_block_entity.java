package com.simulationtown.industry;

import com.simulationtown.block;
import com.simulationtown.building.BuildingData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.UUID;

public class industry_block_entity extends BlockEntity implements  BuildingData {
    public String i_building_id = "";
    int[] i_building_box ;
    public double i_GDP;
    public int i_block_count;
    public UUID i_builder_UUID;

    public BlockPos i_town_pos;

    public BlockPos i_work_pos_first;
    public BlockPos i_work_pos_end;

    public UUID i_player_UUID;

    public String i_building_Type;

    /** 建造时的旋转步数 (0~3), NPC 重建/重建预览用 */
    public int i_rotation_steps = 0;

    public String employ_npc = "";
    public String builder_name = "";
    public boolean i_build_state = false;
    public double i_Completion_level = 0.0;


    public industry_block_entity(BlockPos pos, BlockState state) {
        super(block.IBE.get(), pos, state);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("employ_npc", this.employ_npc);
        tag.putString("builder_name", this.builder_name);
        tag.putBoolean("build_state", this.i_build_state);
        tag.putDouble("completion", this.i_Completion_level);
        tag.putDouble("i_GDP",this.i_GDP);
        tag.putInt("i_block_count",this.i_block_count);
        tag.putInt("i_rotation_steps",this.i_rotation_steps);
        if  (this.i_building_box!=null){
            tag.putIntArray("i_building_box",this.i_building_box);
        }
        if (this.i_building_id!=null){
            tag.putString("i_building_id",this.i_building_id);
        }
        if(this.i_builder_UUID!=null){
            tag.putUUID("i_builder_UUID",this.i_builder_UUID);
        }

        if(this.i_town_pos!=null){
            tag.putLong("i_town_pos",this.i_town_pos.asLong());
        }
        if (this.i_work_pos_first!=null){
            tag.putLong("i_work_pos_first",this.i_work_pos_first.asLong());
        }
        if (this.i_work_pos_end!=null){
            tag.putLong("i_work_pos_end",this.i_work_pos_end.asLong());
        }
        if(this.i_player_UUID!=null){
            tag.putUUID("i_player_UUID",this.i_player_UUID);
        }
        if(this.i_building_Type!=null){
            tag.putString("i_building_Type",this.i_building_Type);
        }

    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.employ_npc = tag.getString("employ_npc");
        this.builder_name = tag.getString("builder_name");
        this.i_build_state = tag.getBoolean("build_state");
        this.i_Completion_level = tag.getDouble("completion");
        this.i_building_box=tag.getIntArray("i_building_box");
        this.i_building_id=tag.getString("i_building_id");
        this.i_GDP=tag.getDouble("i_GDP");
        this.i_block_count=tag.getInt("i_block_count");
        this.i_rotation_steps=tag.getInt("i_rotation_steps");
        if (tag.hasUUID("i_builder_UUID")) {
            this.i_builder_UUID=tag.getUUID("i_builder_UUID");
        }

        if(tag.contains("i_town_pos")){
            this.i_town_pos=BlockPos.of(tag.getLong("i_town_pos"));
        }
        if(tag.contains("i_work_pos_first")){
            this.i_work_pos_first=BlockPos.of(tag.getLong("i_work_pos_first"));
        }
        if(tag.contains("i_work_pos_end")){
            this.i_work_pos_end=BlockPos.of(tag.getLong("i_work_pos_end"));
        }
        if(tag.contains("i_player_UUID")){
            this.i_player_UUID=tag.getUUID("i_player_UUID");
        }
        if(tag.contains("i_building_Type")){
            this.i_building_Type=tag.getString("i_building_Type");
        }
    }
    public UUID i_get_builder_UUID(){
        return this.i_builder_UUID;
    }
    public void i_sava_builder_uuid(UUID u2){
        if(u2!=null){
            this.i_builder_UUID=u2;
            this.setChanged();
        }
    }
    public void save_building_Type(String s){
        this.i_building_Type=s;
        this.setChanged();
    }

    public void setBuildingBounds(BoundingBox box) {
        if (box == null) {
            this.i_building_box = null;
            this.setChanged();
        } else {
            this.i_building_box = new int[]{
                    box.minX(), box.minY(), box.minZ(),
                    box.maxX(), box.maxY(), box.maxZ()};
            this.setChanged();
        }

    }

    public BlockPos get_i_work_pos_first(){
        return this.i_work_pos_first;
    }
    public BlockPos get_i_work_pos_end(){
        return this.i_work_pos_end;
    }
    public void  set_i_work_pos_first(BlockPos pos){
        this.i_work_pos_first =pos;
        this.setChanged();
    }
    public void  set_i_work_pos_end(BlockPos pos){
        this.i_work_pos_end =pos;
        this.setChanged();
    }


    public BoundingBox getBuildingBounds() {
        if (i_building_box == null || i_building_box.length != 6) return null;
        return new BoundingBox(i_building_box[0], i_building_box[1], i_building_box[2],
                i_building_box[3], i_building_box[4], i_building_box[5]);
    }

    public void setBuildingId(String id) {
        this.i_building_id = id == null ? "" : id;
        this.setChanged();
    }

    public String getBuildingId() {
        return this.i_building_id;
    }

    public double get_i_GDP(){
        return this.i_GDP;
    }
    public void sava_i_GDP(double i){
        this.i_GDP=i;
        this.setChanged();

    }
    public int get_i_block_count(){
        return this.i_block_count;
    }
    public void sava_i_block_count(){
        if (this.i_block_count !=0){
            this.setChanged();
        }
    }


    public String getEmployNpc() {
        return this.employ_npc;
    }


    public String getBuilderName() {
        return this.builder_name;
    }


    public boolean isBuildFinished() {
        return this.i_build_state;
    }


    public double getCompletionLevel() {
        return this.i_Completion_level;
    }

    // ---- 给以后写建造逻辑用的写入方法 ----
    public void setEmployNpc(String name) {
        this.employ_npc = name == null ? "" : name;
        this.setChanged();
    }

    public void setBuilderName(String name) {
        this.builder_name = name == null ? "" : name;
        this.setChanged();
    }

    public void setCompletion(double value) {
        this.i_Completion_level = Math.max(0.0, Math.min(1.0, value));
        this.setChanged();
    }

    public void setBuildFinished(boolean finished) {
        this.i_build_state = finished;
        this.setChanged();
    }




    @Override
    public int getRotationSteps() {
        return this.i_rotation_steps;
    }

    @Override
    public void setRotationSteps(int steps) {
        this.i_rotation_steps = ((steps % 4) + 4) % 4;
        this.setChanged();
    }

    @Override
    public BlockPos getBindPos() {
        return this.getBlockPos();
    }

    public void set_block_count(int i){
        this.i_block_count=i;
        this.setChanged();

    }

    @Override
    public void settown(BlockPos bp){
        this.i_town_pos=bp;

    }


    public UUID get_i_player_UUID(){
        return  i_player_UUID;
    }
    public void  set_player_UUID(UUID ud){
        this.i_player_UUID=ud;
        this.setChanged();
    }
}

