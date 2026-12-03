# AGENTS.md — Paths-Role 模组前后关系与工作守则

> 这份文件写给在本模组目录工作的 agent，记录模组的依赖前后关系、目录结构、构建与测试方式。
> 内容只写「已经验证过的事实」，推测单独标注。

---

## 0. 模组身份

- **模组名**：命途角色（Paths-Role）
- **mod id**：`pathsrole`
- **主类**：`org.agmas.pathsrole.PathsRoleMod`（`ModInitializer`）/ `PathsRoleModClient`（`ClientModInitializer`）
- **定位**：星穹列车（StarRailExpress）的非官方角色附属包，新增命途角色与玩法。
- **版本**：`1.1.0`（`gradle.properties` 的 `mod_version`）

## 1. 依赖前后关系（重要）

Paths-Role 的运行时/编译前置有两条，缺一不可：

| 前置 | jar | 提供的包 | 说明 |
|---|---|---|---|
| **StarRailExpress（星穹列车）** | `libs/star_rail_express-4.3.0.jar` | `io.wifi.starrailexpress.*`（SRERole/TMMRoles/NormalRole/CustomWinnerRole 等 api）、`org.agmas.harpymodloader.*`（HarpyModLoader，含 `setRoleMaximum`/`RoleAssignmentManager`）、`org.agmas.noellesroles.*`（NoellesRoles）、`pro.fazeclan.river.stupid_express.*`（StupidExpress） | 主前置，`modImplementation` |
| **Wathe（api 模组）** | `libs/wathe-1.3.2-1.21.1.jar` | `dev.doctor4t.wathe` | 用户自己的 api 模组，`modCompileOnly`（编译期依赖） |

- 其余依赖（由 loom 拉取）：Fabric API、Cardinal Components API（`cca` 6.1.1）、GeckoLib 4.9.2、MixinExtras。
- 可选依赖：Simple Voice Chat（`modCompileOnly`，语音相关 `voice/` 包）。
- **上游源码位置（只读，不可修改）**：`..\参照模组项目（如果你是ai不可修改这里）\`
  - `StarRailExpress-master`（星穹列车源码，含 `InitModRolesMax`、`SRERole`、`SpawnInfoConfig`）
  - `Wathe-main`（api 模组源码）
  - `NoellesRoles-main`（NoellesRoles 源码）

## 2. 目录结构

```
src/main/java/org/agmas/pathsrole/
├── PathsRoleMod.java            # 服务端主入口（注册物品/方块/实体/角色/网络）
├── PathsRoleModClient.java      # 客户端主入口（渲染/屏幕/HUD）
├── init/                        # 注册：ModRoles(角色) ModItems ModBlocks ModEntities ModModifiers ModSounds
├── game/roles/paths/            # 各命途角色逻辑
│   ├── equilibrium/reimu/       # 灵梦（均衡）
│   ├── the_hunt/bountyhunter/   # 赏金猎人（巡猎）
│   ├── nihility/shion/          # 紫苑（虚无）
│   ├── elation/kira/            # 吉良吉影（欢愉）
│   ├── abundance/josuke/        # 仗助（丰饶）
│   └── abundance/pig/           # 猪猪（丰饶）
├── content/                     # 方块/实体/物品
├── client/                      # 客户端渲染/屏幕/widget（仅客户端）
├── network/                     # 网络 payload（C2S/S2C）
├── mixin/                       # mixin（client 子目录为仅客户端）
├── command/                     # 命令
└── util/                        # 工具类
```

## 3. 角色清单与核心机制

| 角色 | ID | 类型 | 概率 enableChance | 说明 |
|---|---|---|---|---|
| 灵梦 REIMU | `pathsrole:reimu` | NormalRole | `1` | 特殊中立，神社巫女 |
| 赏金猎人 BOUNTY_HUNTER | `pathsrole:bounty_hunter` | NormalRole | `10000` | 杀手方中立，需 ≥10 玩家 |
| 紫苑 SHION | `pathsrole:shion` | CustomWinnerRole | `6000` | 特殊中立，独立胜利 |
| 吉良吉影 KIRA | `pathsrole:kira` | NormalRole | `-1`（必出） | 杀手方，占 2 位，不可被随机 |
| 仗助 JOSUKE | `pathsrole:josuke` | NormalRole | `-1` | 义警队，`setRoleMaximum(...,0)` 不独立刷新，随吉良吉影占位出现 |
| 猪猪 PIG | `pathsrole:pig` | NormalRole | `1` | 特殊中立 |

**概率语义**（来自上游 `SRERole.getRoundMaxCount`）：`-1`=必出；`0`=永不出；`1`=1/10000；`6000`=60%；`10000`=100%。

**生效链路**：每轮 `autoRoleMaxCount`（上游 `InitModRolesMax`）遍历普通角色调用 `getRoundMaxCount`，按 `enableChance` 抽选并覆盖 `setRoleMaximum` 的初始值。

## 4. 构建与部署

```powershell
# 构建（JDK 21+，项目自带 gradlew）
cd Paths-Role-mods
.\gradlew.bat build
# 产物：build/libs/Paths-Role-1.1.0.jar
```

- 前置 jar 需先放入 `libs/`（`star_rail_express-4.3.0.jar`、`wathe-1.3.2-1.21.1.jar`），不随仓库提交。
- JDK 21+（Temurin 推荐），内存 ≥4GB（`gradle.properties` 已配 `-Xmx4G`）。

## 5. 测试端（TestServer）

- 独立服务端位置：`..\TestServer\`
- 启动：`start-test.ps1`（`java -jar fabric-server-launch.jar nogui`），当前用 `openjdk-26` 路径。
- `..\TestServer\mods\` 已包含：`star_rail_express-4.3.0.jar`、`wathe-1.3.2-1.21.1.jar`、`Paths-Role-1.1.0.jar`、`sre-lib-1.0.3.jar`、`Train double-kghua-2.1.0.jar` 及大量渲染/性能 mod。
- 部署新 jar：覆盖 `..\TestServer\mods\Paths-Role-1.1.0.jar` 后重启服务端。

## 6. 已知坑

- **服务端/客户端类隔离**：`@Environment(EnvType.CLIENT)` 方法内的 lambda 合成方法不继承注解，客户端类引用不会被剥离，会导致服务端 `NoClassDefFoundError`。客户端类调用应放在 `PathsRoleModClient` 或显式隔离。
- **`setCanSetSpawnInfoInConfig(false)`**：设为 false 的角色不会被写入/覆盖服务器配置文件；解锁（移除该调用）后旧配置不覆盖、新配置按代码值写入。
- **git 未提交改动**：审查当前改动用 `git diff`；回滚用 `git restore`。