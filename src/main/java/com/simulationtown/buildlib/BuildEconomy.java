package com.simulationtown.buildlib;

import com.buildlib.api.PreBuildEvent;
import com.simulationtown.buildlib.api.NpcBuildApi;
import com.simulationtown.SimulationTown;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 建造扣费 (从 buildlib 的 BuildStructurePayload 迁入, 2026-11-29):
 * managerOnly 委派建造 = 购买蓝图, 按建筑伴生 json 的 cost 扣玩家 PLAYER_JINGJI.
 *
 * <p>buildlib 在真正开建前 fire {@link PreBuildEvent} (可取消); 这里监听它:
 * 查价 → 余额够就扣钱放行, 不够就取消并提示. 钱在"建造"这一步付,
 * 之后雇佣 NPC 不再收费; 资金是 double, 造价支持小数.</p>
 */
@EventBusSubscriber(modid = "simulation_town")
public final class BuildEconomy {

    private BuildEconomy() {}

    @SubscribeEvent
    public static void onPreBuild(PreBuildEvent e) {
        if (!e.isManagerOnly()) return;   // 只有委派建造 (买蓝图) 收费

        double cost = NpcBuildApi.costFor(e.context());
        if (cost <= 0) return;            // 免费 / 没写 cost 字段

        double money = e.player().getData(SimulationTown.PLAYER_JINGJI.get());
        if (money < cost) {
            e.setCanceled(true);
            e.refuse("资金不足: " + e.context() + " 需要 " + fmt(cost) + ", 你只有 " + fmt(money));
            return;
        }
        e.player().setData(SimulationTown.PLAYER_JINGJI.get(), money - cost);
        e.player().sendSystemMessage(net.minecraft.network.chat.Component.literal(
            "支付了 " + fmt(cost) + " 购买蓝图").withStyle(net.minecraft.ChatFormatting.YELLOW));
    }

    /** 金额显示: 整数不带小数点, 小数保留 2 位 ("500" / "0.4") */
    private static String fmt(double v) {
        return v == Math.floor(v) && !Double.isInfinite(v)
            ? String.valueOf((long) v) : String.format("%.2f", v);
    }
}
