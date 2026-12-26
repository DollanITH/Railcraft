# Railcraft Fork 自定义改动 → DollanCustomized 迁移清单

> 用途：把 `E:\mdk\Railcraft`（DollanITH/Railcraft fork）里所有自改代码迁移到
> 独立 mod `E:\mdk\DollanCustomized`（modid=`dollancustomized`，Cleanroom 1.12.2），
> 从而**不再分发修改版 Railcraft**，规避 Railcraft License 红线。
>
> 基线：官方 `CovertJaguar/Railcraft` mc-1.12.2 分支，commit `34416755`（Beta-8, 2022-06-29）。
> 对照范围：`34416755..HEAD`。

---

## 一、迁移总策略（重要，先读）

三类改动的迁移方式完全不同：

| 类别 | 例子 | 迁移方式 | License 风险 |
|---|---|---|---|
| **A. 新增内容** | 新轨道类型 `REINFORCED_GROUND`、POV 车 | 在 DollanCustomized 里**独立注册**（自己的 modid） | ✅ 低（属于 addon） |
| **B. 修改 Railcraft 本体逻辑** | 机车 5 级速度、高速轨道参数、连挂物理、拖拽 | **只能 Mixin** 在运行时改 Railcraft 内部类 | ⚠️ 中（灰色，不复制源码文本即可） |
| **C. 注册表/枚举侵入** | `RailcraftCarts.BASIC→NORMAL`、`EntityIDs.CART_NORMAL` | **禁止照搬**——这是改 Railcraft 注册表。应改为在 DollanCustomized 里**新增自己的实体/方块**，不碰 Railcraft 枚举 | ⚠️ 中 |

**核心原则：**
1. DollanCustomized 已经是独立 modid，`dependencies.gradle` 已通过 `curse.maven:railcraft-51195:3853491`（`modImplementation`）依赖 Railcraft 原版——这条依赖**保持不变**，继续用官方 Railcraft，不再用自己的魔改 fork。
2. **一切新增内容注册在 `dollancustomized` 下**，绝不往 `mods.railcraft.*` 包写实现类（除非是 API 包的 MIT 部分）。
3. **行为修改全部用 Mixin**，目标是 Railcraft 内部类，但**不要复制 Railcraft 源码文本**（手写钩子即可）。
4. fork 里 `Railcraft.java` 移除 `certificateFingerprint` 和 `fingerprintError` 的改动**不需要迁移**（那是为了魔改版能运行；DollanCustomized 用原版 Railcraft，指纹校验不涉及你的 mod）。

---

## 二、迁移清单（按文件）

### 2.1 机车 5 级速度（B 类 → Mixin）

**来源改动文件（fork）：**
- `src/main/java/mods/railcraft/common/carts/EntityLocomotive.java`
- `src/main/java/mods/railcraft/client/gui/GuiLocomotive.java`

**改动内容：**
- `EntityLocomotive` 内枚举 `LocoSpeed`：`SLOWEST(1), SLOWER(2), NORMAL(3), FASTER(4), MAX(5)`（原来 4 级，新增 `FASTER`，`MAX` 索引 4→5）。
- 速度上限表（`updateSpeed` 里 `switch(speed)`）：
  - SLOWEST: `0.1f → 0.125f`
  - SLOWER: `0.2f → 0.25f`
  - NORMAL: `0.3f → 0.4f`
  - FASTER(新增): `0.5f`
  - 默认（MAX）: `0.4f → 0.6f`
- `getMaxSpeed()` 映射（`case NORMAL: return 6` 变为 `case NORMAL/FASTER: return 6`）。
- `GuiLocomotive`：速度按钮从 `>`, `>>`… 显示改为显示数字级别（`String.valueOf(speed.getLevel())`，宽度 `12`）。

**迁移方式（Mixin）：**
- 在 DollanCustomized 新建 `mixin/EntityLocomotiveMixin`，`@Inject` 或 `@Redirect`：
  - 钩住 `updateSpeed` 的速度上限逻辑，覆写为 5 级数值表；
  - `@Redirect` 钩 `getMaxSpeed` 返回值映射。
- 注意 `LocoSpeed` 是枚举且带 `shiftUp/shiftDown`，第 4/5 级来自 `ordinal`，Mixin 覆写时以数值常量覆盖即可，**不要**尝试向枚举加常量。
- GUI：钩 `GuiLocomotive` 的按钮 label 生成逻辑，或直接接受原版 `>` 样式（非必需，可按需）。

> 目标文件（新建）：`DollanCustomized/src/main/java/com/jhxiaochen/dollancustomized/mixin/EntityLocomotiveMixin.java`（+ GUI Mixin 可选）

---

### 2.2 高速轨道 / 强化轨速度参数（B 类 → Mixin）

**来源改动文件（fork）：**
- `src/main/java/mods/railcraft/common/blocks/tracks/behaivor/HighSpeedTools.java`
- `src/main/java/mods/railcraft/common/blocks/tracks/behaivor/SpeedController.java`

**改动内容：**
- `HighSpeedTools`：
  - `SPEED_EXPLODE: 0.5f → 1.0f`
  - `SPEED_CUTOFF: 0.499f → 0.525f`
  - `SPEED_SLOPE: 0.45f → 0.55f`
- `SpeedController`：
  - `REINFORCED.MAX_SPEED: 0.499f → 0.7125f`，并**删除**弯道/上坡降速分支（`CORNER_SPEED`）。
  - `getMaxSpeed` 默认返回值：`0.4f → 0.7f`。

**迁移方式（Mixin）：**
- 钩 `HighSpeedTools` 的静态常量（`@Shadow`/`@Accessor` 或 `@Redirect` 读取处）。
- 钩 `SpeedController.REINFORCED.getMaxSpeed` 与默认 `getMaxSpeed`，返回新常量。
- 这些是 `final` 常量/枚举方法，优先用 `@Redirect` 替换**读取**它们的方法（如 `checkSafetyAndExplode`），或在方法入口 `@Inject` 覆写返回值。

> 目标文件：`DollanCustomized/.../mixin/HighSpeedToolsMixin.java`、`SpeedControllerMixin.java`

---

### 2.3 连挂物理 / 列车限速 / 脱轨检测（B 类 → Mixin，工作量最大）

**来源改动文件（fork）：**
- `src/main/java/mods/railcraft/common/carts/LinkageHandler.java`（**317 行，最大改动**）
- `src/main/java/mods/railcraft/common/carts/Train.java`
- `src/main/java/mods/railcraft/common/carts/CartBaseMaintenance.java`

**改动内容（LinkageHandler）：**
- `LINK_DRAG: 0.95 → 0.98`
- `STIFFNESS: 0.7 → 0.8`；`HS_STIFFNESS: 0.7 → 0.75`
- `DAMPING: 0.4 → 0.2`；`HS_DAMPING: 0.3 → 0.15`
- `FORCE_LIMITER: 6.0 → 8.0`
- 新增方法：`getMaxCoupledSpeed`、`enforceSpeedLimit`、`isOnCurve`、`checkOrderIntegrity`、`repairOrder`、`applyOrderCorrection`、`monitorCouplingTension`、`checkProgressiveDerailment`、`findNearestRail`
- 新增常量：`MAX_COUPLED_SPEED_STRAIGHT=1.0`、`MAX_COUPLED_SPEED_CURVE=0.64`、`MIN_COUPLED_LENGTH_SPEED=2`、`MIN_LINK_DISTANCE=0.5`、`MAX_LINK_DISTANCE=8`、`ORDER_CHECK_INTERVAL=10`，`orderCheckTimers` Map
- 新增依赖：`CartConstants.TAG_DERAIL`（需在 `CartBaseMaintenance` 或常量类补常量）
- `adjustVelocity` 里新增：联挂后按列车长度/弯道限速、耦合张力监测。

**改动内容（Train）：**
- 新增 `get(int index)` 方法（按 index 取车，返回 `@Nullable`）。

**改动内容（CartBaseMaintenance）：**
- `DRAG_FACTOR: 0.9 → 0.95`

**迁移方式（Mixin）：**
- 这是**最复杂**的迁移点。策略：
  - 方法级：`@Inject` 钩 `adjustVelocity`、`onMinecartUpdate` 等入口，在结尾调用你**自己实现**的限速/张力/脱轨逻辑（在 DollanCustomized 普通类里实现，不依赖复制 RC 源码）。
  - 常量：`@Redirect` 或 `@Accessor` 覆写 `LINK_DRAG`/`STIFFNESS`/`DAMPING`/`FORCE_LIMITER` 的读取处。
  - `Train.get(index)`：`@Inject` 到 `Train` 类，或在你的普通工具类里自行实现索引遍历（`Train` 已实现 `Iterable`，可用 `Iterator` 数到 index）。
  - `CartConstants.TAG_DERAIL`：在 DollanCustomized 定义同名字符串常量（"derail"，需核对 fork 里实际值），不要依赖 RC 内部类。
- **强烈建议**：把这些物理逻辑全部实现为 DollanCustomized 的**独立工具类**（如 `TrainPhysicsHandler`），Mixin 只做"调用你的逻辑"这一层，降低对 RC 内部耦合，也便于以后维护。

> 目标文件：`DollanCustomized/.../mixin/LinkageHandlerMixin.java` + `DollanCustomized/.../common/TrainPhysicsHandler.java`

---

### 2.4 POV 车（A 类 → 独立新增实体，不碰 Railcraft 注册表）

**来源改动文件（fork）：**
- `src/main/java/mods/railcraft/common/carts/EntityPOVCart.java`（新文件）
- `EntityCartBasic.java`（`getMountedYOffset=0.25`、`shouldRiderSit=false`、`getCartType→NORMAL`、去掉 `applyDrag`）
- `RailcraftCarts.java`（`BASIC` 改为 POV 车、新增 `NORMAL`、`fromCart`/`fromClass` 改判）
- `EntityIDs.java`（`CART_NORMAL=8`）
- `ModuleCore.java`（注册 `NORMAL`+`BASIC`）
- `VillagerTrades.java`（`cheap.add(NORMAL)`）

**改动内容（POV 车本质）：** 一个继承 `EntityCartBasic` 的矿车，`getMountedYOffset=0.875`，`shouldRiderSit` 默认 true（骑乘者坐在车顶），视角车。

**⚠️ 关键提醒：**
- **不要**在 DollanCustomized 里照搬 `RailcraftCarts.BASIC→NORMAL` 那套枚举改动。那是把 Railcraft 原版 BASIC 矿车换掉，属于改 Railcraft 注册表，License 上接近"魔改本体"。
- 正确做法：在 DollanCustomized **新增自己的实体类** `EntityDollanPOVCart`（继承 `net.minecraft.entity.item.EntityMinecart` 或 RC 的公开实体基类），注册为 `dollancustomized` 下的新实体（新 EntityID、新 spawn egg/物品），复用 RC 的 API 让其被列车系统识别（如有公开接口）。

**迁移方式：**
- 新建 `EntityDollanPOVCart`（参考 fork 里 `EntityPOVCart` 的**行为**：`getMountedYOffset`、NBT、渲染范围、`getCartType` 返回你自定义的容器）。
- 注册：`RegistryEvent.Register<Entity>` 注册实体 + 实体 ID（用 `dollancustomized` 命名空间）。
- 新增物品（spawn 用），在 `DollanRegistry` 注册。
- **不修改** `RailcraftCarts`、`EntityIDs`、`ModuleCore`、`VillagerTrades`（这些是 RC 内部，Mixin 都不必碰——POV 车是你的独立内容）。

> 目标文件：`DollanCustomized/.../common/entity/EntityDollanPOVCart.java` + 注册代码入 `DollanRegistry.java`

---

### 2.5 新轨道类型 REINFORCED_GROUND（A 类 → 独立注册）

**来源改动文件（fork）：**
- `RailcraftBlocks.java`：`TRACK_FLEX_REINFORCED_GROUND`（`BlockTrackFlex` + `ItemTrackStateless`）
- `TrackTypes.java`：`REINFORCED_GROUND`（`TrackIngredients.RAIL_REINFORCED + RAILBED_STONE`，`CollisionHandler.NULL`，`SpeedController.REINFORCED`，`resistance 80F`）
- `ModuleTracksReinforced.java`：注册该方块
- `TrackKitBooster.java`：`onMinecartPass` 里把 `REINFORCED_GROUND` 也按 REINFORCED 处理

**⚠️ 关键提醒：**
- **不要**往 `mods.railcraft.*` 的 `TrackTypes` 枚举加值（那是改 RC 本体）。
- 正确做法：利用 **Railcraft API（MIT）** 的轨道扩展点。DollanCustomized 已有 `common/block/rail` 包，且 fork 里 api-railcraft 是 MIT 可自由用。
- 若 RC 1.12.2 API 不允许第三方注册 TrackType（前面分析过 TrackKit API 底层锁死问题），则这条轨道做成**独立轨道方块**（`BlockRailBase` 子类 + 自己的 TileEntity/逻辑），注册在 `dollancustomized` 下，接入 RC 列车识别 API。

**迁移方式：**
- 新建轨道方块 + 轨道物品，注册进 `DollanRegistry`（modid=`dollancustomized`）。
- 参考 fork 里 `track_flex_reinforced_ground` 的 blockstate / model / texture json（见 2.6 资源清单）迁到 `DollanCustomized/src/main/resources/assets/dollancustomized/`。
- 把 `TrackKitBooster` 的改动改写到你自己的轨道逻辑里（若你的轨道是 booster 兼容的）。
- 若 RC 公开 API 支持注册 TrackType，优先走 API；否则用独立方块。

> 目标：`DollanCustomized/.../common/block/rail/BlockDollanReinforcedGroundRail.java`（+ item + registry + 资源）

---

### 2.6 存档数据转换（旧世界方块 / 实体迁移，重要）

> 服务器迁移后，旧世界存档里**已经放置的轨道方块**和**已存在的矿车实体**必须正确转换，否则会变成空气方块 / 消失或实体错位。DollanCustomized 已有 `fixes/Remaper.java`，采用 **MissingMappings 事件 + DataFixer** 机制，存档转换应**复用并扩展它**，不要另起炉灶。

#### 2.6.1 方块转换（已有机制，直接加映射）

`Remaper.java` 已实现 `RegistryEvent.MissingMappings<Block>` 监听（`onMissingBlockMappings`），用 `blockRemappings`（同 namespace）/ `blockRemappings1`（跨 namespace）两张表 + `ignoredMappings` 集合。

**新增映射（在 `Remaper.java` 的 `static {}` 块）：**
```java
// 旧 fork 里注册在 railcraft: 命名空间下的轨道方块 → dollancustomized: 新方块
blockRemappings1.put("track_flex_reinforced_ground", "dollancustomized:track_flex_reinforced_ground");
```
- 用 `blockRemappings1`（值是完整 `modid:name`），因为旧方块 namespace 是 `railcraft`，新方块是 `dollancustomized`，跨 namespace 必须走 `blockRemappings1`。
- 前提：DollanCustomized 里**必须已注册**同名的 `dollancustomized:track_flex_reinforced_ground` 方块（见 2.5），否则 `ForgeRegistries.BLOCKS.getValue` 返回 `Blocks.AIR`，`remap` 不会生效。
- `ignoredMappings` 里那些轨道配件（`*_sl` 等）按需保留。

#### 2.6.2 物品转换（已有机制，直接加映射）

`Remaper.java` 已有 `RegistryEvent.MissingMappings<Item>` 监听（`onMissingItemMappings`）。

**新增映射：**
```java
itemRemappings.put("track_flex_reinforced_ground", "track_flex_reinforced_ground");
// 或跨 namespace 用 blockRemappings1（物品监听里也查了 blockRemappings1）
```
- 轨道物品 `railcraft:track_flex_reinforced_ground` → `dollancustomized:track_flex_reinforced_ground`。因 `itemRemappings` 保留原 namespace，若新物品 namespace 是 `dollancustomized`，应**走 `blockRemappings1`**（物品监听里同样检查了 `blockRemappings1`），值写 `"dollancustomized:track_flex_reinforced_ground"`。
- 注意：物品监听里对 `blockRemappings1` 用的是物品注册表查找，需确认新轨道物品在 `ForgeRegistries.ITEMS` 里注册名一致。

#### 2.6.3 TileEntity 转换（如有独立 TE）

若新轨道用独立 TileEntity（`BlockDollanReinforcedGroundRail` 自带 TE），旧世界若存的是 `railcraft:track_flex_reinforced_ground` 的 TE：
- `Remaper.getRemappedTileName()` 已提供按 `blockRemappings` 查找的 hook，但**默认只查 `blockRemappings`（同 namespace）**。若新 TE 是 `dollancustomized:` 命名空间，需扩展该方法支持跨 namespace 表，或在 DataFixer 里处理。
- **优先方案**：让新轨道 TE 的注册名沿用与方块一致的路径，并在 `tileRemappings` 补映射。
- 若新轨道是"无 TE 的纯方块"（fork 里 `BlockTrackFlex` + `ItemTrackStateless` 本身无独立逻辑），则 TE 层无需转换，跳过此节。

#### 2.6.4 实体转换（矿车，⚠️ 独立机制，不是 MissingMappings）

**关键区别：** 方块/物品走 `RegistryEvent.MissingMappings`（加载时按 ID 重映射）；**实体走 DataFixer**（`FixTypes.ENTITY` / `FixTypes.CHUNK`），因为实体是按类型实例化的，MissingMappings 不适用于实体 ID。

**旧世界实体现状（fork 的 `RailcraftCarts`）：**
- fork 里 `BASIC(0, "cart_basic", EntityPOVCart.class, ...)` —— 你把 **POV 车** 挂在了 `railcraft:cart_basic` 这个 ID 上。
- 同时新增 `NORMAL(0, "cart_normal", EntityCartBasic.class, ...)` 作为原版普通矿车。
- 即：旧世界里 `railcraft:cart_basic` = **POV 车**，`railcraft:cart_normal` = **普通矿车**。

**迁移后：** 原版 Railcraft 的 `railcraft:cart_basic` 回归为普通矿车（EntityCartBasic），`cart_normal` 是 fork 自造的、原版没有。

**必须处理两个方向：**
1. **`railcraft:cart_basic`（旧 POV 车）→ `dollancustomized:pov_cart`**：把旧世界里的 POV 车实体重映射到你新注册的 `EntityDollanPOVCart`（见 2.4）。
2. **`railcraft:cart_normal`（fork 自造的普通矿车）→ 原版 `railcraft:cart_basic`**：fork 里 `cart_normal` 是普通矿车，原版无此 ID，若不处理会变空气。应重映射回原版 `railcraft:cart_basic`（普通矿车）。

**实现方式（在 `Remaper.registerFixable()` 里加 DataFixer 修复器）：**
- 新增 `FixTypes.ENTITY` 的 fixer，读取实体的 `id` 字段（NBT 里的实体 ID），按上表改写。
- 参照现有 `ItemDataFixable` / `BlockFlatteningDefinitions` / `ItemFlatteningDefinitions` 的模式写 `EntityDataFixable`。
- 需要确认旧实体 NBT 里 `id` 存的是 `"railcraft:cart_basic"` / `"railcraft:cart_normal"` 字符串。

> ⚠️ **陷阱提醒：**
> - 实体转换**不能用** `MissingMappings`，必须 DataFixer，否则旧矿车会消失。
> - 若你在 fork 里还改过普通矿车的 spawn 物品 / 配方（`EntityCartBasic.getCartType→NORMAL`、`fromCart` 判断 `Items.MINECART`），迁移后这些原版行为回退，普通矿车应统一用原版 `cart_basic`。
> - POV 车建议注册为独立实体 ID（如 `dollancustomized:pov_cart`），不要占用 `railcraft:cart_basic`。

---

### 2.7 资源 / 模型 / 贴图文件

**来源（fork `src/main/resources` 相对官方新增/修改）：**
- 轨道模型：`assets/railcraft/models/block/outfitted/type/*_reinforced_ground*`（新）、`track_flex_reinforced_ground*`、`outfitted/unified/reinforced_ground/*`（新，junction/turnout/wye）、`blockstates/tracks/outfitted/type/reinforced_ground.json`、`blockstates/track_flex_reinforced_ground.json`
- 贴图：`textures/blocks/tracks/flex/track_flex_0*.png`（新增）、`outfitted/type/reinforced_ground.png`（新增）
- 物品模型：`models/item/track_flex_reinforced_ground.json`
- 还有大量**改造原版轨道渲染**的 json（`models/minecraft/...`、`rail_curved` 等）——这些是改了原版 MC/RC 轨道外观，若也要保留，用资源包或 DollanCustomized 的模型覆写实现。
- lang：`assets/railcraft/lang/zh_cn.lang` / `en_us.lang` 里对速度等级、新轨道、POV 车的文案改动。

**迁移方式：**
- 新轨道/新物品的资源：改命名空间为 `dollancustomized`，拷入 `DollanCustomized/src/main/resources/assets/dollancustomized/`。
- 原版轨道外观改造：单独做成**资源包**（不随 mod 打包），或确认是否还需要。
- 语言键：新增文案放 `DollanCustomized/src/main/resources/assets/dollancustomized/lang/`。

---

## 三、无需迁移的部分（明确排除）

| 改动 | 原因 |
|---|---|
| `Railcraft.java` 移除 fingerprint | 魔改版专用，DollanCustomized 用原版 RC，不需要 |
| `TextureAtlasSheet.java` null image 防护 | 若属于你遇到的 bug 修复，可搬；但依赖 RC 内部类，谨慎，非核心 |
| `.github/workflows/*` | fork 的 CI，迁移到 DollanCustomized 的 CI 单独配 |
| `api-railcraft` 子模块改动 | 该目录是 MIT 可自由用；如你在 API 层有自定义扩展，可单独并入 DollanCustomized 依赖 |

---

## 四、迁移后验证清单

1. **依赖**：DollanCustomized 用官方 `curse.maven:railcraft`，确认服务器装的是**原版 Railcraft**，不再是魔改 jar。
2. **5 级速度**：游戏内机车 GUI 出现 5 个速度档位，各档实测速度符合数值表。
3. **高速/强化轨**：高速轨爆炸阈值、强化轨直道/弯道速度符合新参数。
4. **连挂物理**：多节车厢弯道限速、张力、脱轨回轨行为正常，无越变/穿模。
5. **POV 车**：能放置、能骑乘、视角正确、能被列车连接系统识别。
6. **新轨道**：可放置、列车可过、booster 兼容、渲染正常、能存档读档。
7. **存档转换（旧世界）**：用迁移前的存档启动，确认——
   - 旧 `railcraft:track_flex_reinforced_ground` 方块正确变为 `dollancustomized` 新方块（非空气）；
   - 旧物品栏里轨道物品正常保留；
   - 旧 POV 车 `railcraft:cart_basic` 变 `dollancustomized:pov_cart`，旧 `cart_normal` 回退为原版普通矿车，均不消失、不报错；
   - 存档加载无 missing-block 报错刷屏。
8. **不破坏其他 mod**：DollanCustomized 原有功能（Remaper、站牌、道路等）回归正常。

---

## 五、风险提示

- **连挂物理（2.3）** 是最大风险点：它深度依赖 `LinkageHandler` 内部时序和 `Train` 结构，Mixin 覆写极易造成列车抖动/脱节。建议做成独立 `TrainPhysicsHandler`，先在小规模测试，再接入 Mixin。
- **POV 车** 若想复用 RC 列车系统，需确认 RC 对"非 RailcraftCarts 枚举的车"的兼容（`ILinkableCart` 等公开接口是否够用）。
- **新轨道** 若 RC 1.12.2 的 TrackType/TrackKit API 不支持第三方注册，则只能做独立轨道方块，工作量明显大于 fork 里"加一个枚举值"。
- **Licence 合规**：全程不修改、不打包、不分发 Railcraft 本体；DollanCustomized 保持独立 modid，所有新增内容注册在 `dollancustomized` 下；行为修改仅用 Mixin 且不复制 RC 源码文本。
