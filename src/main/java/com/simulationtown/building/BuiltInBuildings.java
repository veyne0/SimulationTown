package com.simulationtown.building;

import com.buildlib.structure.BuildingScanner;
import com.simulationtown.SimulationTown;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/*AI写的类，用于释放内置建筑资源。
 * resources 里直接放做好的 官方建筑包.zip (simulation_town/buildings/官方建筑包.zip),
 * 启动时原样复制到游戏目录的建筑文件夹 (simulation_town_buliding), 每次覆盖 ——
 * 官方包内容以模组 jar 为准; 玩家自定义建筑放自己的 zip 包, 命名不同即互不影响. */
@EventBusSubscriber(modid = SimulationTown.MOD_ID)
public final class BuiltInBuildings {

    /** classpath 里 zip 的位置 (resources 下). */
    private static final String RESOURCE_ZIP = "/simulation_town/buildings/官方建筑包.zip";
    /** 释放目标文件名 (选包界面按这个名字显示). */
    private static final String PACK_NAME = "官方建筑包.zip";

    private BuiltInBuildings() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent e) {
        try {
            deployAll();
        } catch (Throwable t) {
            SimulationTown.LOGGER.warn("[内置建筑] 释放失败: {}", t.toString());
        }
    }

    /** 启动释放入口: 把 resources 里的官方建筑包 zip 复制到建筑文件夹 (覆盖), 返回释放字节数 */
    public static int deployAll() {
        Path target = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get()
            .resolve(BuildingScanner.DEFAULT_ROOT_DIR)
            .resolve(PACK_NAME);
        try (InputStream in = BuiltInBuildings.class.getResourceAsStream(RESOURCE_ZIP)) {
            if (in == null) {
                SimulationTown.LOGGER.warn("[内置建筑] resources 里没有 {} (跳过释放)", RESOURCE_ZIP);
                return 0;
            }
            Files.createDirectories(target.getParent());
            Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ex) {
            SimulationTown.LOGGER.warn("[内置建筑] 写包失败 {}: {}", target, ex.toString());
            return 0;
        }
        SimulationTown.LOGGER.info("[内置建筑] 释放官方建筑包: {}", target);
        return 1;
    }
}
