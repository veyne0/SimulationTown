package com.simulationtown.NPC;

import com.simulationtown.AI.*;
import com.simulationtown.GUI.npc_GUI;

import com.simulationtown.residence.residence_block_entity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;

import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;


import static com.simulationtown.SimulationTown.TOWN_CENTER;


public class NPC extends PathfinderMob {
    public  SimpleContainer inventory = new SimpleContainer(27);
    public String job;
    public String npc_state;
    /** SHOPER 专用: 所属商店建筑的 buildingId (如 "special/杂货铺"), 商品从这里读; 非商店为 null  */
    public String shopBuildingId;
    public int skinIndex = (int)(Math.random()*10);
    public BlockPos NPC_home;
    public BlockPos guanliblock_pos;
    public BlockPos town_pos;

    public String need;
    public float hunger_level =20;

    public static  BlockPos Restaurant_pos;


    public NPC(EntityType<? extends PathfinderMob> type, Level level) {

        super(type, level);
        this.setCanPickUpLoot(true);
        if (this.getNavigation() instanceof GroundPathNavigation gp) {
            gp.setCanOpenDoors(true);
            gp.setCanPassDoors(true);
            gp.setCanFloat(true);
        }

    }
    private static final EntityDataAccessor<Integer> DATA_SKIN =
            SynchedEntityData.defineId(NPC.class, EntityDataSerializers.INT);

    /** job 同步到客户端 (npc_GUI 靠它决定"建造材料"按钮出不出来, 结构两边必须一致) */
    private static final EntityDataAccessor<String> DATA_JOB =
            SynchedEntityData.defineId(NPC.class, EntityDataSerializers.STRING);

    public static  final EntityDataAccessor<String> NPC_STATE=SynchedEntityData.defineId(NPC.class,EntityDataSerializers.STRING);
    public static  final EntityDataAccessor<Float> Hunger_Level =SynchedEntityData.defineId(NPC.class,EntityDataSerializers.FLOAT);

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_SKIN, 0);
        builder.define(DATA_JOB, "");
        builder.define(NPC_STATE,"");
        builder.define(Hunger_Level,this.hunger_level);
    }

    /** 设置皮肤并同步到客户端 (普通字段客户端拿不到, 必须走 entityData) */
    public void setSkinIndex(int i) {
        this.skinIndex = i;
        this.entityData.set(DATA_SKIN, i);
    }
    public SimpleContainer getNpcInventory() {
        return inventory;
    }
    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 30.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }
    @Override
    public void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this));
        this.goalSelector.addGoal(2,new pick_thing(this));
        this.goalSelector.addGoal(1,new kanshu_goal(this));
        this.goalSelector.addGoal(0, new go_home_goal(this));
        this.goalSelector.addGoal(3, new RandomStrollGoal(this, 1.0D));
        this.goalSelector.addGoal(1, new PanicGoal(this, 1.0D));
        this.goalSelector.addGoal(1,new shopper_goal(this));
        this.goalSelector.addGoal(0,new OpenDoorGoal(this,true));
        this.goalSelector.addGoal(1,new farmer_goal(this));
        this.goalSelector.addGoal(0,new eat_goal(this));


    }
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("NpcInventory", this.inventory.createTag(this.registryAccess()));// ListTag, 含槽位号
        if(this.job!=null){
            tag.putString("job",this.job);
        }
        if(this.shopBuildingId!=null){
            tag.putString("shopid",this.shopBuildingId);
        }
        tag.putInt("skinindex",this.skinIndex);
        if(this.npc_state !=null){
            tag.putString("npc_state",this.npc_state);
        }
        if(this.NPC_home!=null){
            tag.putLong("NPC_home",this.NPC_home.asLong());
        }
        if(this.guanliblock_pos!=null){
            tag.putLong("guanli",this.guanliblock_pos.asLong());
        }
        if(this.town_pos!=null){
            tag.putLong("town_pos",this.town_pos.asLong());
        }
        if(this.need !=null){
            tag.putString("need",this.need);
        }
        if(NPC.Restaurant_pos!=null){
            tag.putLong("Restaurant_pos",NPC.Restaurant_pos.asLong());
        }
        tag.putFloat("hunger_level",this.hunger_level);

    }


    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("NpcInventory", 9)) {
            this.inventory.fromTag(tag.getList("NpcInventory", 10),this.registryAccess());
        }
        this.job=tag.getString("job");
        this.shopBuildingId=tag.contains("shopid")?tag.getString("shopid"):null;
        this.skinIndex=tag.getInt("skinindex");
        this.entityData.set(DATA_SKIN, this.skinIndex);   // 读档也要进 watcher, 客户端才知道
        this.entityData.set(DATA_JOB, this.job == null ? "" : this.job);
        this.entityData.set(Hunger_Level,this.hunger_level);

        if(this.npc_state !=null){
            this.entityData.set(NPC_STATE,this.npc_state);
        }
        if(tag.contains("NPC_home")){
            this.NPC_home=BlockPos.of(tag.getLong("NPC_home"));

        }
        if(tag.contains("guanli")){
            this.guanliblock_pos=BlockPos.of(tag.getLong("guanli"));
        }
        if(tag.contains("town_pos")){
            this.town_pos=BlockPos.of(tag.getLong("town_pos"));
        }
        if(tag.contains("need")){
            this.need=tag.getString("need");
        }

        if(tag.contains("Restaurant_pos")){
            NPC.Restaurant_pos=BlockPos.of(tag.getLong("Restaurant_pos"));
        }
        if(tag.contains("hunger_level")){
            this.hunger_level=tag.getFloat("hunger_level");
        }

    }
    public static BlockPos get_Restaurant_pos(){
        return  Restaurant_pos;
    }
    public static void  set_Restaurant_pos(BlockPos pos){
          Restaurant_pos=pos;
    }
    public void set_hunger(float f){
        f=Math.max(0f,f);
        this.hunger_level=f;
        this.entityData.set(Hunger_Level,f);

    }

    public int getSkinIndex() {
        return this.entityData.get(DATA_SKIN);
    }

    /** 客户端也能读的职业 (走 watcher 同步; 客户端构建界面时判断 Builder 用) */
    public String getJobSynced() {
        String j = this.entityData.get(DATA_JOB);
        return j == null ? "" : j;
    }

    public float get_hunger(){
        return this.entityData.get(Hunger_Level);
    }
    public void set_NPC_state(){
        if(getJobSynced() !=null &&getJobSynced().isEmpty()){
            this.entityData.set(NPC_STATE,"空闲");
        }
    }

    public void openInventoryFor(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider(
                (id, playerInv, p) -> ChestMenu.threeRows(id, playerInv, this.inventory),
                this.getName()));
    }

    public void set_job(String n){
        this.job=n;
        this.entityData.set(DATA_JOB, n == null ? "" : n);   // 同步到客户端
    }

    public void unemploy_NPC(){
        this.job="";
        this.entityData.set(DATA_JOB, "");
        this.entityData.set(NPC_STATE,"空闲");
        this.guanliblock_pos=null;
        this.shopBuildingId="";
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        return npc_GUI.onInteract(this, player, hand);
    }

    @Override
    public  void pickUpItem(ItemEntity itemEntity) {
        ItemStack itemStack = itemEntity.getItem();


        ItemStack remaining = this.inventory.addItem(itemStack);

        // 如果还有剩余的（说明背包满了装不下）
        if (remaining.isEmpty()) {
            // 全部装进去了！
            itemEntity.discard(); // 销毁地上的物品实体
            this.take(itemEntity, itemStack.getCount()); // 播放原版捡东西的音效和动画
        } else {

            itemEntity.setItem(remaining);
        }
    }

    public void set_NPC_home(BlockPos pos ){
        Level l = this.level();
        if(!l.isClientSide()){
            BlockEntity be = l.getBlockEntity(pos);
            if(be instanceof residence_block_entity){
                this.NPC_home=((residence_block_entity) be).getBindPos();

            }
        }

    }
    public void qingli_NPC_home(Player player) {
        BlockPos po =player.getData(TOWN_CENTER);
        if(po !=null){
            this.NPC_home=po;
        }else{
            this.NPC_home = null;
        }
    }

    /*这个应该在雇佣时将NPC绑定管理方块，然后再把NPC的工作范围设置为管理方法里设置的范围，AI写GUI时要先调用这个方法绑定*/
    public void set_guanliblock_pos(BlockPos pos){
        this.guanliblock_pos=pos;
    }
    public void qingli_guanliblock_pos(){
        this.guanliblock_pos=null;
    }

    public void set_npc_state(String s){
        this.npc_state=s;
        if(s==null){return;}
        this.entityData.set(NPC_STATE,s==null? "空闲":s);
    }

    public String get_npc_state(){
        return this.entityData.get(NPC_STATE);
    }

    @Override
    public void tick() {
        super.tick();
        this.updateSwingTime();
    }
    public void set_npc_town_pos(BlockPos pos){
        this.town_pos=pos;
    }
    public BlockPos get_npc_town_pos(){
        return this.town_pos;
    }


}

