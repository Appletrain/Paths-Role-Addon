# AGENTS.md — Paths-Role 模组工作守则

> 写给在本模组目录工作的 agent：依赖关系、目录结构、构建/测试方式、已知坑。
> 只写已验证的事实；推测会标注。

---

## 0. 模组身份与仓库

- **模组名**：命途角色（Paths-Role）
- **mod id**：`pathsrole`
- **版本**：`1.1.0`（`gradle.properties` 的 `mod_version`）
- **主类**：`org.agmas.pathsrole.PathsRoleMod`（服务端）/ `PathsRoleModClient`（客户端）
- **定位**：星穹列车（StarRailExpress）的非官方角色附属包
- **许可证**：GPL-3.0
- **合作仓库**：`https://github.com/Appletrain/Paths-Role-Addon`（旧地址 `Sparklehua/StarRail-Express-Extended-Paths-Role-Addon` 已 301 重定向到这里）

## 1. 依赖前后关系（重要）

| 前置 | jar（放 `libs/`） | 提供的包 | 说明 |
|---|---|---|---|
| **StarRailExpress** | `star_rail_express-5.0.0.jar` | `io.wifi.starrailexpress.*`、`org.agmas.harpymodloader.*`、`org.agmas.noellesroles.*`、`pro.fazeclan.river.stupid_express.*` | 主前置，`modImplementation` |
| **Wathe** | `wathe-1.3.2.jar` | `dev.doctor4t.wathe` | `modCompileOnly` |
| **HabiTrain Core** | `habitrain_core-2.1.2.jar` | `com.habitrain.core.*` | `modCompileOnly`，软依赖 |
| **habi_role_port** | `habi_role_port-1.1.0.jar` | `com.habi.roleport.*` | `modCompileOnly`，软依赖 |
| **Train double-kghua** | `western_cowboy-3.5.0.jar` | `com.cowboymod.*` | `modCompileOnly`，软依赖 |
| **Simple Voice Chat** | `voicechat-fabric-1.21.1-2.6.18.jar` | `de.maxhenkel.voicechat.*` | `modCompileOnly`，可选 |

- Maven 依赖：Fabric API 0.116.13、Cardinal Components 6.1.3（base/entity/world）、GeckoLib 4.9.2、MixinExtras 0.4.1（内嵌）。
- `libs/*.jar` 不随仓库提交（`.gitignore` 已排除），新环境需自行补齐。
- **上游源码（只读，不可修改）**：`..\参照模组项目（如果你是ai不可修改这里）\`
- **其他模组源码（只读）**：`..\临时\`（详见其中 `README-模组清单与只读说明.txt`）

## 2. 目录结构

```
src/main/java/org/agmas/pathsrole/
├── PathsRoleMod.java            服务端入口（注册物品/方块/实体/角色/网络/命令）
├── PathsRoleModClient.java      客户端入口（渲染/界面/HUD/按键/配置加载）
├── init/                        ModRoles(角色) ModItems ModBlocks ModEntities ModModifiers ModSounds
├── game/roles/paths/            角色逻辑
│   ├── equilibrium/reimu/       灵梦
│   ├── the_hunt/bountyhunter/   赏金猎人
│   ├── nihility/shion/          紫苑
│   ├── elation/kira/            吉良吉影
│   └── abundance/               仗助、丰饶猪
├── content/                     方块 / 实体 / 物品
├── client/                      客户端渲染、界面、HUD
│   ├── renderer/                实体/方块渲染（含 SheerHeartEntityRenderer）
│   └── model/                   SheerHeartModelConfig（模型手动调节）
├── network/                     网络包（C2S / S2C）
├── mixin/                       Mixin（client 子目录仅客户端）
├── command/                     命令
└── util/                        工具类

src/main/resources/assets/pathsrole/
├── geo/                         GeckoLib 模型（sheer_heart.geo.json，52 骨骼 / 124 方块 / 128×128）
├── textures/                    贴图
├── models/                      物品模型
├── lang/                        中英文语言文件
└── sounds/
```

## 3. 角色清单

| 角色 | ID | 类型 | enableChance | 上限 | 说明 |
|---|---|---|---|---|---|
| 灵梦 REIMU | `pathsrole:reimu` | NormalRole | `1` | 1 | 特殊中立，均衡巫女 |
| 赏金猎人 BOUNTY_HUNTER | `pathsrole:bounty_hunter` | NormalRole | `10000` | 1 | 杀手方中立 |
| 紫苑 SHION | `pathsrole:shion` | CustomWinnerRole | `6000` | 1 | 独立胜利 |
| 吉良吉影 KIRA | `pathsrole:kira` | NormalRole | `-1`（必出） | 1 | 杀手方，占 2 位 |
| 仗助 JOSUKE | `pathsrole:josuke` | NormalRole | `-1` | 0 | 义警，随吉良占位出现 |
| 丰饶猪 PIG | `pathsrole:pig` | NormalRole | `1` | 1 | 特殊中立 |

概率语义（上游 `SRERole.getRoundMaxCount`）：`-1`=必出；`0`=永不出；`1`=1/10000；`6000`=60%；`10000`=100%。

## 4. 构建与测试

```powershell
cd C:\Users\yuan\Desktop\work\Paths-Role-1.1.0-src
.\gradlew.bat build --no-daemon --no-watch-fs
# 产物：build/libs/Paths-Role-1.1.0.jar（约 1.34 MB）
```

- JDK 21+（当前环境 `C:\Users\yuan\.jdks\openjdk-26.0.2.1`）
- 必须加 `--no-daemon --no-watch-fs`：Windows 上 watch 文件系统偶发报错
- 测试：`gradlew test`，现有两组、共 12 个用例，全绿才算通过
  - `PathsRoleAuditTest`：服务端字节码隔离、mixin 配置、资源完整性、语言文件对齐等
  - `SheerHeartModelAuditTest`：GeckoLib 解析 geo、贴图尺寸、渲染器/实体装配校验

## 5. 测试服（TestServer）

- 位置：`..\TestServer\`，MC 1.21.1 官方端 + Fabric Loader 0.18.2
- 启动：双击 `TestServer\start.bat`（`java -Xms2G -Xmx5G -jar fabric-server-launch.jar nogui`）
- `mods\` 内是完整整合包（约 85 个模组），改完本模组后覆盖 `Paths-Role-1.1.0.jar` 再启动
- 烟测方式（不接客户端也能验证）：`server.properties` 已开 RCON（端口 25575，密码 `smoke`），可用 RCON 执行：
  - `summon pathsrole:sheer_heart 0 -55 0 {NoAI:1b}`
  - `setblock 2 -60 0 pathsrole:donation_box`
  - `flowerdoll status`
- 注意：枯萎穿心在**非对局状态会自毁**（设计如此），summon 后立刻查询可能已经消失

## 6. 模型管线（枯萎穿心）

1. 用 Blockbench 打开 `..\模型调节器\sheer_heart_ingame.bbmodel` 编辑
2. 双击 `..\模型调节器\重新导入并构建.bat`：调用 `tools/bbmodel2geo.py` 转成 `geo/sheer_heart.geo.json` + 覆盖贴图，然后自动 build
3. 转换规则：分组 → 骨骼（origin 作 pivot）；普通方块逐面 UV 原样保留；自由网格 → 包围盒方块（骨骼名加 `approx_` 前缀）
4. 游戏内还能微调：`config/pathsrole/sheer_heart_model.json`（缩放/位移/旋转/逐骨骼显隐，改完 1 秒生效，F6 强制重载）

## 7. 已删除的功能（不要再去代码里找）

| 功能 | 状态 |
|---|---|
| 神社场景（结构文件/建造器/60 秒传送） | 已删除，神社改为发放赛钱箱 |
| 神社语音（Simple Voice Chat 插件） | 已删除，`voicechat` entrypoint 已移除 |
| 迷迷后台（界面 + `/mimi` 指令 + 状态文件） | 已删除 |
| 阿哈赐福（修饰符 + 头部缩放 Mixin + 转移逻辑） | 已删除 |
| shipper（观察隐身 + 剧情章节） | 已删除 |
| 旧的 Java 手写穿心模型（13 方块 LayerDefinition） | 已替换为 GeckoLib geo 模型 |

## 8. 已知坑

- **服务端/客户端类隔离**：客户端类只在 `PathsRoleModClient` 或显式客户端入口引用；`@Environment` 内 lambda 的合成方法不继承注解，会导致服务端 `NoClassDefFoundError`。审计测试会扫这个。
- **`pathsrole.mixins.json` 是 `required: true`**：注入失败会直接崩，改 mixin 后必须跑服务端验证。
- **`setCanSetSpawnInfoInConfig(false)`**：设为 false 的角色不会被写入服务器配置。
- **Windows 控制台编码**：pwsh 里直接看中文源码会乱码（GBK/UTF-8），读文件用编辑器或 `read` 工具，不要凭控制台输出判断内容。
- **`.bat` 里不要写中文**：cmd 按 GBK 解析 UTF-8 会报错；脚本一律用英文。
- **git**：改动前 `git status`；回滚用 `git restore`/新分支，禁止 `git reset --hard`；`git checkout -- <file>` 会被安全策略拦截，用 `git show HEAD:path` 写回。

## 9. 工作流程

1. 先给方案，再动手；报错先分析原因，不要绕。
2. 一次只处理一个明确问题；改完立即 `build` + `test`。
3. 声称"修好了"必须有证据：构建成功、测试通过、服务端日志或 RCON 实测结果。
4. 提交信息用 `类型(范围): 说明`，例如 `fix(pig): ...`、`feat(sheerheart): ...`。
5. 只改本模组；上游与其他模组一律只读。

## 10. 分支与上传规则（2026-12-07 起）

- **只用 `main` 一个分支**：本地就在 `main` 上开发，`git push origin main` 直接上线。
- **不要再建功能分支**、不要往远端推新分支。
- 需要回滚点时用**标签**（`git tag rollback-YYYYMMDD`）或直接记提交哈希，不用分支。
- 仓库默认分支就是 `main`；GitHub 上应当只有 `main` 一个分支。
