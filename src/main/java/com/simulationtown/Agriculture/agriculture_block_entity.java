package com.simulationtown.Agriculture;

import com.simulationtown.block;
import com.simulationtown.building.BuildingData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.UUID;

public class agriculture_block_entity extends BlockEntity implements BuildingData {
    public String a_building_id = "";
    int[] a_building_box ;
    public double a_GDP;
    public int a_block_count;
    public UUID a_builder_UUID;
    public BlockPos a_town_pos;

    public BlockPos a_work_pos_first;
    public BlockPos a_work_pos_end;

    public UUID a_player_UUID;
    public String a_building_Type;

    /** 建造时的旋转步数 (0~3), NPC 重建/重建预览用 */
    public int a_rotation_steps = 0;

    public String employ_npc = "";
    public String builder_name = "";
    public boolean i_build_state = false;
    public double i_Completion_level = 0.0;

    public agriculture_block_entity(BlockPos pos, BlockState state) {
        super(block.ABE.get(), pos, state);
    }



    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("employ_npc", this.employ_npc);
        tag.putString("builder_name", this.builder_name);
        tag.putBoolean("build_state", this.i_build_state);
        tag.putDouble("completion", this.i_Completion_level);
        tag.putDouble("a_GDP",this.a_GDP);
        tag.putInt("a_block_count",this.a_block_count);
        tag.putInt("a_rotation_steps",this.a_rotation_steps);
        if  (this.a_building_box!=null){
            tag.putIntArray("a_building_box",this.a_building_box);
        }
        if (this.a_building_id!=null){
            tag.putString("a_building_id",this.a_building_id);
        }
        if(this.a_builder_UUID!=null){
            tag.putUUID("a_builder_UUID",this.a_builder_UUID);
        }
        if(this.a_player_UUID !=null){
            tag.putUUID("a_player_UUID",this.a_player_UUID);
        }
        if(this.a_building_Type!=null){
            tag.putString("a_building_Type",this.a_building_Type);
        }


        if(this.a_town_pos!=null){
            tag.putLong("a_town_pos",this.a_town_pos.asLong());
        }
        if (this.a_work_pos_first!=null){
            tag.putLong("a_work_pos_first",this.a_work_pos_first.asLong());
        }
        if (this.a_work_pos_end!=null){
            tag.putLong("a_work_pos_end",this.a_work_pos_end.asLong());
        }
    }
    public BlockPos get_a_work_pos_first(){
        return this.a_work_pos_first;
    }
    public BlockPos get_a_work_pos_end(){
        return this.a_work_pos_end;
    }
    public void  set_a_work_pos_first(BlockPos pos){
        this.a_work_pos_first =pos;
        this.setChanged();
    }
    public void  set_a_work_pos_end(BlockPos pos){
        this.a_work_pos_end =pos;
        this.setChanged();
    }


    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.employ_npc = tag.getString("employ_npc");
        this.builder_name = tag.getString("builder_name");
        this.i_build_state = tag.getBoolean("build_state");
        this.i_Completion_level = tag.getDouble("completion");
        this.a_building_box=tag.getIntArray("a_building_box");
        this.a_building_id=tag.getString("a_building_id");
        this.a_GDP=tag.getDouble("a_GDP");
        this.a_block_count=tag.getInt("a_block_count");
        this.a_rotation_steps=tag.getInt("a_rotation_steps");
        if (tag.hasUUID("a_builder_UUID")) {
            this.a_builder_UUID=tag.getUUID("a_builder_UUID");
        }


        if(tag.contains("a_town_pos")){
            this.a_town_pos=BlockPos.of(tag.getLong("a_town_pos"));
        }
        if(tag.contains("a_work_pos_first")){
            this.a_work_pos_first=BlockPos.of(tag.getLong("a_work_pos_first"));
        }
        if(tag.contains("a_work_pos_end")){
            this.a_work_pos_end=BlockPos.of(tag.getLong("a_work_pos_end"));
        }
        if(tag.contains("a_player_UUID")){
            this.a_player_UUID=tag.getUUID("a_player_UUID");
        }
        if(tag.contains("a_building_Type")){
            this.a_building_Type=tag.getString("a_building_Type");
        }


    }
    public UUID a_get_builder_UUID(){
        return this.a_builder_UUID;
    }

    public void a_sava_builder_uuid(UUID u1){
        if(u1!=null){
            this.a_builder_UUID=u1;
            this.setChanged();
        }

    }

    public void save_building_Type(String s){
        this.a_building_Type=s;
        this.setChanged();
    }


    public void setBuildingBounds(BoundingBox box) {
        if (box == null) {
            this.a_building_box = null;
            this.setChanged();
        } else {
            this.a_building_box = new int[]{
                    box.minX(), box.minY(), box.minZ(),
                    box.maxX(), box.maxY(), box.maxZ()};
            this.setChanged();
        }

    }

    public BoundingBox getBuildingBounds() {
        if (a_building_box == null || a_building_box.length != 6) return null;
        return new BoundingBox(a_building_box[0], a_building_box[1], a_building_box[2],
                a_building_box[3], a_building_box[4], a_building_box[5]);
    }
    public void setBuildingId(String id) {
        this.a_building_id = id == null ? "" : id;
        this.setChanged();
    }

    public String getBuildingId() {
        return this.a_building_id;
    }

    @Override
    public String getEmployNpc() {
        return this.employ_npc;
    }

    @Override
    public String getBuilderName() {
        return this.builder_name;
    }

    @Override
    public boolean isBuildFinished() {
        return this.i_build_state;
    }

    @Override
    public double getCompletionLevel() {
        return this.i_Completion_level;
    }

    public double get_a_GDP(){
        return this.a_GDP;
    }
    public void sava_a_GDP(double a){
        this.a_GDP=a;
        this.setChanged();

    }
    public int get_a_block_count(){
        return this.a_block_count;
    }
    public void sava_a_block_count(){
        if (this.a_block_count !=0){
            this.setChanged();
        }
    }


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
        return this.a_rotation_steps;
    }

    @Override
    public void setRotationSteps(int steps) {
        this.a_rotation_steps = ((steps % 4) + 4) % 4;
        this.setChanged();
    }

    @Override
    public BlockPos getBindPos() {
        return this.getBlockPos();
    }

    public void set_block_count(int i){
        this.a_block_count=i;
        this.setChanged();

    }

    @Override
    public void settown(BlockPos bp){
        this.a_town_pos=bp;

    }

    public UUID get_a_player_UUID(){
        return  a_player_UUID;
    }
    public void  set_player_UUID(UUID ud){
        this.a_player_UUID=ud;
        this.setChanged();
    }
}
