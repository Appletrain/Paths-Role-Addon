# Paths-Role（命途角色）

《星穹列车》（StarRailExpress）的非官方角色附属模组，为列车添加强调「命途」的角色与玩法。

- 模组 id：`pathsrole`
- 版本：`1.1.0`
- 游戏版本：Minecraft **1.21.1** / Fabric
- 许可证：GPL-3.0

> 本模组是 StarRailExpress 的附属包，**不能单独运行**，必须与上游一起安装。

---

## 环境要求

| 依赖 | 版本 | 说明 |
|---|---|---|
| Minecraft | 1.21.1 | |
| Fabric Loader | ≥ 0.18.2 | |
| Fabric API | 0.116.x | |
| **StarRailExpress** | ≥ 5.0.0 | 上游主模组，必需 |
| Wathe | 1.3.2 | 上游依赖 |
| HabiTrain Core | ≥ 2.1.0 | 软依赖（缺失时部分兼容逻辑不生效） |
| habi_role_port | ≥ 1.1.0 | 软依赖 |
| western_cowboy（Train double-kghua） | ≥ 3.5.0 | 软依赖 |
| GeckoLib | ≥ 4.9.2 | 模型渲染 |
| Cardinal Components API | ≥ 6.1.3 | 数据组件 |
| Simple Voice Chat | 可选 | 语音相关 |

---

## 构建

前置 jar 需手动放进 `libs/`（不随仓库提交，`.gitignore` 已排除）：

```
libs/star_rail_express-5.0.0.jar
libs/wathe-1.3.2.jar
libs/habitrain_core-2.1.2.jar
libs/habi_role_port-1.1.0.jar
libs/western_cowboy-3.5.0.jar
libs/voicechat-fabric-1.21.1-2.6.18.jar
```

然后：

```bash
# Windows
gradlew.bat build --no-daemon --no-watch-fs

# Linux / macOS
./gradlew build --no-daemon --no-watch-fs
```

产物：`build/libs/Paths-Role-1.1.0.jar`

要求 JDK 21+（开发时使用 JDK 26 验证通过）。

运行测试（含模型/资源审计）：

```bash
gradlew.bat test
```

---

## 角色

| ID | 名称 | 类型 | 概要 |
|---|---|---|---|
| `pathsrole:reimu` | 均衡的巫女 | 特殊中立 | 神社巫女：赛钱箱、结界、飞行、符卡，击杀她的人会被诅咒扣钱 |
| `pathsrole:bounty_hunter` | 赏金猎人 | 杀手方中立 | 通缉令悬赏、临时护盾、靶向左轮 |
| `pathsrole:shion` | 依神紫菀 | 独立胜利 | 贫穷神：坐碗乞讨、债务、百分之一庇护 |
| `pathsrole:kira` | 吉良吉影 | 杀手方 | 枯萎穿心、败者食尘、标记引爆 |
| `pathsrole:josuke` | 东方仗助 | 义警队 | 疯狂钻石、净化、拳击 |
| `pathsrole:pig` | 丰饶猪 | 特殊中立 | 猪皮护盾、飞猪、冲撞、被喂食 |

角色数值以 `init/ModRoles.java` 为准。

---

## 指令

| 指令 | 权限 | 说明 |
|---|---|---|
| `/flowerdoll explosion <true\|false>` | OP | 花花玩偶爆炸总开关（默认关闭，写入配置文件） |
| `/flowerdoll defer <true\|false>` | OP | 玩偶爆炸破坏的方块改为对局结束再复原 |
| `/flowerdoll status` | OP | 查看上面两项状态 |
| `/forceSpawnPos set\|clear\|status` | OP | 强制出生点 |
| `/forceReadyArea set\|clear\|status` | OP | 强制准备区 |
| `/clear_donation_boxes` | OP | 清理地图上的赛钱箱 |
| `/shrineexport ...` | OP | 导出神社（选区内方块）为 JSON，有体积上限 |
| `/shionDebt` `/shionBowl` `/pigForm` `/qr_force` | OP | 调试用 |

---

## 配置文件

| 文件 | 内容 |
|---|---|
| `config/pathsrole/flower_doll.json` | 花花玩偶爆炸开关（默认 `false`） |
| `config/pathsrole/sheer_heart_model.json` | 枯萎穿心模型调节（缩放/位移/旋转/逐骨骼微调，F6 热重载） |

---

## 目录结构

```
src/main/java/org/agmas/pathsrole/
├── PathsRoleMod.java          服务端入口（注册物品/方块/实体/角色/网络/命令）
├── PathsRoleModClient.java    客户端入口（渲染/界面/HUD/按键）
├── init/                      注册表（角色、物品、方块、实体、修饰符、音效）
├── game/roles/paths/          各命途角色逻辑
│   ├── equilibrium/reimu/     灵梦
│   ├── the_hunt/bountyhunter/ 赏金猎人
│   ├── nihility/shion/        紫菀
│   ├── elation/kira/          吉良吉影
│   └── abundance/             仗助、丰饶猪
├── content/                   方块 / 实体 / 物品
├── client/                    客户端渲染、界面、模型调节
├── network/                   网络包（C2S / S2C）
├── mixin/                     Mixin（client 子目录为仅客户端）
├── command/                   指令
└── util/                      工具类
```

模型资源：

```
src/main/resources/assets/pathsrole/
├── geo/                        GeckoLib 模型（枯萎穿心）
├── textures/                   贴图
├── models/                     物品模型
├── lang/                       中英文语言文件
└── sounds/                     音效
```

---

## 合作规范

1. **只改本模组**（`pathsrole`）；不要修改上游或其他模组源码。
2. 需要与别的模组配合时，在本模组内做兼容（软依赖、反射、接口判断），不要改对方。
3. 服务端 / 客户端严格隔离：客户端类只在 `PathsRoleModClient` 或显式客户端入口引用，避免服务端 `NoClassDefFoundError`。
4. 改动前先确认 `git status` 干净；用分支留回滚点，不要 `git reset --hard`。
5. 提交前跑 `gradlew build`，保证构建与测试通过。

---

## 致谢

- [StarRailExpress](https://github.com/) —— 上游主模组
- Wathe / HabiTrain Core / habi_role_port / Train double-kghua —— 兼容与联调支持
- GeckoLib、Cardinal Components API —— 渲染与数据组件
