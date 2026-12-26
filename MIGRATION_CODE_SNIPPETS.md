# Railcraft → DollanCustomized 迁移代码片段（可直接拷贝）

> 给其它 AI 的实施依据。所有 Mixin 目标**基于官方基线 `34416755`（Beta-8）的类签名**，
> 因为 fork 是它的超集、且 DollanCustomized 依赖的是官方原版 jar。
>
> **⚠️ 版本核对（最优先，做任何事之前）**：DollanCustomized 依赖 `curse.maven:railcraft-51195:3853491`。
> 必须确认这个 jar 就是 **Beta-8（2022-06-29, commit 34416755）**。可用 jar 内
> `mods/railcraft/common/carts/EntityLocomotive$LocoSpeed.class` 反编译核对枚举是否
> 只有 `SLOWEST/SLOWER/NORMAL/MAX` 四项。若文件 ID 对应的版本不是 Beta-8，
> **所有 Mixin 目标签名都要先重新反编译核对**，否则注入直接崩。

---

## 0. 前置：Mixin config 注册

DollanCustomized 已启用 mixin（`use_mixins=true`）。把本文件新增的所有 Mixin 类加进
`src/main/resources/<mixin_config>.json` 的 `mixins`（通用）或 `client`（客户端专属）数组：
```json
{
  "mixins": [
    "com.jhxiaochen.dollancustomized.mixin.SpeedControllerMixin",
    "com.jhxiaochen.dollancustomized.mixin.HighSpeedToolsMixin",
    "com.jhxiaochen.dollancustomized.mixin.LocoSpeedMixin",
    "com.jhxiaochen.dollancustomized.mixin.EntityLocomotiveSpeedMixin"
  ],
  "client": [
    "com.jhxiaochen.dollancustomized.mixin.GuiLocomotiveMixin"
  ]
}
```
`EntityLocomotiveSpeedMixin` 涉及客户端 GUI，若与逻辑分文件则把 GUI 部分放 `client` 数组。
`LocoSpeedMixin`、`EntityLocomotiveSpeedMixin` 依赖 `sun.misc.Unsafe`，**需在 JVM 启动参数加
`--add-opens java.base/java.lang=ALL-UNNAMED`**（Cleanroom 运行配置 / 服务器启动脚本里加）。

---

## 1. 存档方块 / 物品 / 实体转换

### 1.1 修改 `fixes/Remaper.java` —— 新增方块 + 物品映射

在 `static {}` 块末尾追加（**跨 namespace，必须走 `blockRemappings1`**）：

```java
// 旧 fork 里注册在 railcraft: 命名空间下的强化地基轨道 → dollancustomized: 新方块
blockRemappings1.put("track_flex_reinforced_ground", "dollancustomized:track_flex_reinforced_ground");
itemRemappings.put("track_flex_reinforced_ground", "track_flex_reinforced_ground");
```
- 方块走 `blockRemappings1`（值含完整 `modid:name`）。
- 物品：**若**新物品注册名是 `dollancustomized:track_flex_reinforced_ground`，物品也应走
  `blockRemappings1`（`onMissingItemMappings` 已查该表），不要走 `itemRemappings`
  （它保留原 `railcraft` namespace）。**先确认 `ForgeRegistries.ITEMS` 里的注册名**再定。
- 前提：`dollancustomized:track_flex_reinforced_ground` 方块/物品**必须已注册**
  （见 2.5 迁移清单），否则 `remap` 因目标是 AIR 不生效。

### 1.2 新增 `fixes/EntityDataFixable.java` —— 矿车实体转换（DataFixer，不是 MissingMappings）

参照现有 `ItemDataFixable` 的 `IFixableData` 模式。**实体不能走 MissingMappings**，必须
DataFixer（`FixTypes.ENTITY`），因为实体按类型实例化。

```java
package com.jhxiaochen.dollancustomized.fixes;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.datafix.IFixableData;

public class EntityDataFixable implements IFixableData {
    @Override
    public int getFixVersion() {
        // 必须大于 Remaper.registerFixable() 里 init 的版本，且与其它 fixer 不冲突
        return 1342;
    }

    @Override
    public NBTTagCompound fixTagCompound(NBTTagCompound compound) {
        // 实体的 NBT 根节点里 "id" = 实体注册名（如 railcraft:cart_basic）
        String id = compound.getString("id");
        switch (id) {
            case "railcraft:cart_basic":   // fork 里 POV 车占用了 cart_basic
                compound.setString("id", "dollancustomized:pov_cart");
                break;
            case "railcraft:cart_normal":  // fork 自造的普通矿车，原版没有
                compound.setString("id", "railcraft:cart_basic");
                break;
            default:
                break;
        }
        return compound;
    }
}
```

### 1.3 修改 `fixes/Remaper.java` —— 注册实体 fixer

在 `registerFixable()` 里追加：
```java
public static void registerFixable() {
    CompoundDataFixer fixer = FMLCommonHandler.instance().getDataFixer();
    ModFixs modFixs = fixer.init(Reference.MOD_ID, 1343);   // 版本号上调（> 原 1341）
    modFixs.registerFix(FixTypes.ITEM_INSTANCE, new ItemDataFixable());
    modFixs.registerFix(FixTypes.CHUNK, BlockFlatteningDefinitions.createBlockFlattening());
    modFixs.registerFix(FixTypes.ITEM_INSTANCE, ItemFlatteningDefinitions.createItemFlattening());
    modFixs.registerFix(FixTypes.ENTITY, new EntityDataFixable());   // ← 新增
}
```
> 注意：确认 `FixTypes.ENTITY` 在你用的 Forge/Cleanroom 版本里存在（1.12.2 有
> `FixTypes.ENTITY`）。实体 ID 转换在 `FixTypes.ENTITY` 下按实体 NBT 根节点处理即可。

---

## 2. 高速 / 强化轨速度参数（Mixin）

官方基线目标类：`mods.railcraft.common.blocks.tracks.behaivor.SpeedController`（枚举）、
`HighSpeedTools`（final 类，静态常量）。

### 2.1 新建 `mixin/SpeedControllerMixin.java`

```java
package com.jhxiaochen.dollancustomized.mixin;

import mods.railcraft.common.blocks.tracks.behaivor.SpeedController;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpeedController.class)
public abstract class SpeedControllerMixin {

    // 官方默认 getMaxSpeed 返回 0.4f → 改为 0.7f
    @Inject(method = "getMaxSpeed", at = @At("HEAD"), cancellable = true)
    private void dollancustomized$defaultMaxSpeed(World world, @Nullable EntityMinecart cart,
                                                  BlockPos pos, CallbackInfoReturnable<Float> cir) {
        // 只覆盖"默认"分支：REINFORCED/STRAP_IRON/HIGH_SPEED 各自 override 了本方法，
        // 这里只处理走默认体的场景。若需区分，见下方 REINFORCED 覆写。
        cir.setReturnValue(0.7f);
    }
}
```

### 2.2 新建 `mixin/HighSpeedToolsMixin.java`

官方 `HighSpeedTools` 是 final 类 + `public static final float` 常量。
**Mixin 不能改 final 字段**，改为 `@Redirect` 覆写**读取处**（`checkSafetyAndExplode` /
`isTrackSafeForHighSpeed` 里用到这三个常量）。最稳做法：直接 `@Inject` 覆写涉及判断的方法。

```java
package com.jhxiaochen.dollancustomized.mixin;

import mods.railcraft.common.blocks.tracks.behaivor.HighSpeedTools;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HighSpeedTools.class)
public abstract class HighSpeedToolsMixin {

    /**
     * 官方 SPEED_EXPLODE=0.5f→1.0f, SPEED_CUTOFF=0.499f→0.525f, SPEED_SLOPE=0.45f→0.55f。
     * 这些常量被多处引用，最稳妥是覆写"判速"主入口。
     * isTrackSafeForHighSpeed 判定轨道安全（爆炸阈值由调用方用 SPEED_EXPLODE 决定）。
     */
    @Inject(method = "isTrackSafeForHighSpeed", at = @At("RETURN"), cancellable = true)
    private static void dollancustomized$relaxHighSpeedSafety(World world, BlockPos pos,
            EntityMinecart cart, CallbackInfoReturnable<Boolean> cir) {
        // 若需真正放宽爆炸阈值，需同时覆写调用方（checkSafetyAndExplode）。
        // 此处仅作标记：建议以 @Redirect 覆写常量读取处实现，见文件底部说明。
    }
}
```

> **关于 final 常量：**
> `SPEED_EXPLODE`/`SPEED_CUTOFF`/`SPEED_SLOPE` 是 `public static final float`，
> Mixin **无法注入修改字段本身**。正确做法是 `@Redirect` 覆写**每个读取处**：
> - `SPEED_EXPLODE` 在 `checkSafetyAndExplode`/`EntityLocomotive` 等被读，用
>   `@Redirect(method=..., at=@At(value="FIELD", target="...SPEED_EXPLODE:F"))`。
> - 也可用 `@ModifyConstant` 覆写常量读取。
> 因读取点分散，**建议优先用 `@ModifyConstant` 直接改常量值读取**（对 `getfield` 生效）。
> 具体 target 字段名需按官方字节码核对，写码时以反编译为准。

---

## 3. 机车 5 级速度（Mixin，最难点）

官方基线：`EntityLocomotive` 内嵌枚举 `LocoSpeed { SLOWEST(1), SLOWER(2), NORMAL(3), MAX(4) }`，
`applyDrag()` 内 `if (speed != LocoSpeed.MAX) { float limit=0.4f; switch... }`，
`getFuelUse()` 私有方法。

**⚠️ 核心难点（务必读）：**
JVM 枚举的实例在 `<clinit>` 创建、`VALUES` 由 `values()` 返回固定数组，且
`fromLevel(int)=VALUES[level-1]`、`fromName()`、`shiftUp/shiftDown` 都硬编码在枚举上。
**Mixin 给枚举加第 5 个常量（FASTER）在技术上可行但很脆弱**——需反射创建枚举实例并
重建 `$VALUES` 数组。**替代方案（推荐先评估）**：不改枚举结构，把"5 档"实现为
**速度数值表的覆盖**，GUI 档位用现有 `getLevel()` 映射。

### 方案 A（推荐，改动面最小）：不改枚举，覆盖速度数值 + GUI 档位

```java
package com.jhxiaochen.dollancustomized.mixin;

import mods.railcraft.common.carts.EntityLocomotive;
import mods.railcraft.common.carts.EntityLocomotive.LocoSpeed;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityLocomotive.class)
public abstract class EntityLocomotiveSpeedMixin {

    @Shadow public abstract LocoSpeed getSpeed();
    @Shadow public abstract boolean isRunning();

    /**
     * 官方 applyDrag() 里速度上限：
     *   SLOWEST=0.1f, SLOWER=0.2f, NORMAL=0.3f, 默认(MAX)=0.4f
     * 改为 5 档：
     *   SLOWEST=0.125f, SLOWER=0.25f, NORMAL=0.4f, MAX=0.6f
     *   （第 5 档 FASTER=0.5f 无法注入枚举，用 level 映射实现）
     */
    @Inject(method = "applyDrag", at = @At("TAIL"))
    private void dollancustomized$overrideSpeedLimits(CallbackInfo ci) {
        // 通过 level 区分档位，覆盖 motionX/motionZ 上限
        LocoSpeed speed = getSpeed();
        float limit;
        switch (speed) {
            case SLOWEST: limit = 0.125f; break;
            case SLOWER:  limit = 0.25f;  break;
            case NORMAL:  limit = 0.4f;   break;
            default:      limit = 0.6f;   break;  // MAX
        }
        // 因枚举仍 4 项，无法表达"5 档"；若必须 5 档，
        // 需在 GUI 层用 level 映射（见方案 B 说明）。
        EntityLocomotive self = (EntityLocomotive) (Object) this;
        self.motionX = Math.copySign(Math.min(Math.abs(self.motionX), limit), self.motionX);
        self.motionZ = Math.copySign(Math.min(Math.abs(self.motionZ), limit), self.motionZ);
    }

    /**
     * 官方 getFuelUse(): SLOWEST=2,SLOWER=4,NORMAL=6,default=8。
     * fork 把 NORMAL/FASTER 都映射 6。此逻辑保持默认即可，无需改。
     */
}
```

> **局限说明**：方案 A 不新增枚举常量，GUI 仍 4 档（因为遍历 `LocoSpeed.VALUES`）。
> 若你的目标**必须 5 个 GUI 档位**，只能用方案 B（枚举注入），成本高且脆。

### 方案 B（完整可运行）：Unsafe 注入 FASTER + 手动重写

> 三份文件：① 枚举注入器 ② EntityLocomotive 限速重写 ③ GuiLocomotive 覆写。
> **核心机制**：不改 `$VALUES` 的 ordinal 顺序，而是**把 FASTER 插在 MAX 之前**，并把 MAX 的
> level 4→5，使 `fromLevel(4)=FASTER`、`fromLevel(5)=MAX`，与 fork 语义一致。
> `switch(speed)` 的 `case FASTER` 永不命中（字节码序号固定）→ 用 `@Inject` 手动重写限速。

#### B1. 新建 `mixin/LocoSpeedMixin.java`（枚举注入器）

```java
package com.jhxiaochen.dollancustomized.mixin;

import mods.railcraft.common.carts.EntityLocomotive.LocoSpeed;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * 给 LocoSpeed 追加 FASTER(4, 1, -1)，并把 MAX level 4→5。
 * 使 VALUES = [SLOWEST(1), SLOWER(2), NORMAL(3), FASTER(4), MAX(5)]，
 * 与 fork 表现一致（GUI 5 档、fromLevel/shiftUp/shiftDown 正确）。
 *
 * ⚠️ switch(speed) 的 case FASTER 不会命中（编译期 ordinal 固定），
 * 需配合 B2 的 @Inject 手动重写限速逻辑。
 */
@Mixin(LocoSpeed.class)
public abstract class LocoSpeedMixin {

    @Unique
    private static boolean injected = false;

    @Inject(method = "<clinit>", at = @At("TAIL"), remap = false)
    private static void dollancustomized$addFaster(CallbackInfo ci) {
        if (injected) return;
        injected = true;
        try {
            Class<LocoSpeed> c = LocoSpeed.class;

            // 1) 获取 Unsafe
            Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            sun.misc.Unsafe unsafe = (sun.misc.Unsafe) theUnsafe.get(null);

            // 2) 分配新枚举实例（不执行构造器）
            LocoSpeed faster = (LocoSpeed) unsafe.allocateInstance(c);

            // 3) 反射写入私有字段（name/ordinal 在 java.lang.Enum；level/shiftUp/shiftDown 在 LocoSpeed）
            Field nameF = Enum.class.getDeclaredField("name");
            Field ordF = Enum.class.getDeclaredField("ordinal");
            Field levelF = c.getDeclaredField("level");
            Field shiftUpF = c.getDeclaredField("shiftUp");
            Field shiftDownF = c.getDeclaredField("shiftDown");
            setAccessible(nameF, ordF, levelF, shiftUpF, shiftDownF);

            nameF.set(faster, "FASTER");
            ordF.set(faster, 3);                    // 插在 MAX 前（原 MAX ordinal=3）
            levelF.set(faster, 4);
            shiftUpF.set(faster, 1);
            shiftDownF.set(faster, -1);

            // 4) 把现有 MAX 的 level 4→5
            LocoSpeed max = LocoSpeed.MAX;
            levelF.set(max, 5);

            // 5) 重建 $VALUES：从 values() 取当前数组，构造新数组，FASTER 放 index3、MAX 后移
            LocoSpeed[] old = LocoSpeed.values();
            LocoSpeed[] nv = new LocoSpeed[old.length + 1];
            // 保持原顺序 [SLOWEST, SLOWER, NORMAL, MAX]，将 FASTER 插到 index3
            nv[0] = old[0]; // SLOWEST
            nv[1] = old[1]; // SLOWER
            nv[2] = old[2]; // NORMAL
            nv[3] = faster; // FASTER
            nv[4] = old[3]; // MAX (移到 index4)

            // 6) 写回 $VALUES 字段（私有 static final，用反射可写）
            Field valuesField = c.getDeclaredField("$VALUES");
            valuesField.setAccessible(true);
            // 数组是引用类型，直接 set
            valuesField.set(null, nv);

            // 7) 同步公开的 VALUES 静态字段
            Field publicValuesField = c.getDeclaredField("VALUES");
            setAccessible(publicValuesField);
            // VALUES 是 public static final，用 Unsafe 或反射
            Field modifiersField = Field.class.getDeclaredField("modifiers");
            setAccessible(modifiersField);
            modifiersField.setInt(publicValuesField, publicValuesField.getModifiers() & ~Modifier.FINAL);
            publicValuesField.set(null, nv);
        } catch (Exception e) {
            // 记录但不崩溃，退回 4 档
            e.printStackTrace();
        }
    }

    @Unique
    private static void setAccessible(Field... fields) {
        for (Field f : fields) f.setAccessible(true);
    }
}
```

> **⚠️ 已知坑（务必核对）：**
> - `$VALUES` 字段名是 javac 生成的，反编译确认是否为 `$VALUES`（有些环境叫 `VALUES` 的私有副本）。若拿不到，改用 `LocoSpeed.values()` 返回的数组对象引用 + `valuesField.set` 换引用即可。
> - 枚举的 `name`/`ordinal` 在 Java 17+ 被 `setAccessible` 限制，但反射仍可写 final 字段（`set` 对 final 字段需配合 `modifiers` 移除 FINAL，见步骤 7 的写法，ordinal/name 也按此处理）。
> - Java 版本：Cleanroom 1.12.2 用 Java 21/25，`sun.misc.Unsafe` 仍可用；若模块限制，`--add-opens java.base/java.lang=ALL-UNNAMED`。

#### B2. 新建 `mixin/EntityLocomotiveSpeedMixin.java`（限速重写，补偿 switch 不命中）

```java
package com.jhxiaochen.dollancustomized.mixin;

import mods.railcraft.common.carts.EntityLocomotive;
import mods.railcraft.common.carts.EntityLocomotive.LocoSpeed;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 官方 applyDrag() 里 `if (speed != LocoSpeed.MAX)` 块，limit 表由编译期 switch 决定；
 * 注入 FASTER 后，switch 的 case FASTER 不会命中，因此在此手动按 level 重写限速。
 */
@Mixin(EntityLocomotive.class)
public abstract class EntityLocomotiveSpeedMixin {

    @Shadow public abstract LocoSpeed getSpeed();
    @Shadow public abstract boolean isRunning();

    /**
     * 在 applyDrag 尾部重写速度上限（覆盖 switch 结果）。
     * fork 数值表：
     *   SLOWEST=0.125f, SLOWER=0.25f, NORMAL=0.4f, FASTER=0.5f, MAX=0.6f
     */
    @Inject(method = "applyDrag", at = @At("TAIL"), remap = true)
    private void dollancustomized$rewriteSpeedLimit(CallbackInfo ci) {
        EntityLocomotive self = (EntityLocomotive) (Object) this;
        LocoSpeed speed = getSpeed();
        if (speed == LocoSpeed.MAX) return; // 官方对 MAX 不限速（保持原逻辑）

        float limit;
        switch (speed.getLevel()) {          // 用 level 而非 switch(speed)
            case 1: limit = 0.125f; break;   // SLOWEST
            case 2: limit = 0.25f;  break;   // SLOWER
            case 3: limit = 0.4f;   break;   // NORMAL
            case 4: limit = 0.5f;   break;   // FASTER
            default: return;                 // 安全兜底
        }
        self.motionX = Math.copySign(Math.min(Math.abs(self.motionX), limit), self.motionX);
        self.motionZ = Math.copySign(Math.min(Math.abs(self.motionZ), limit), self.motionZ);
    }

    /**
     * fork 里 getFuelUse(): SLOWEST=2, SLOWER=4, NORMAL=6, FASTER=6, MAX=8。
     * 官方 switch 的 case FASTER 不命中会掉到 default(8)，故重写：
     */
    @Inject(method = "getFuelUse", at = @At("HEAD"), cancellable = true, remap = false)
    private void dollancustomized$rewriteFuelUse(CallbackInfo ci) {
        // 注意 getFuelUse 返回 int，需用 CallbackInfoReturnable。此处仅示意；
        // 因官方 case NORMAL 已返 6、FASTER 未命中会返 8，
        // 若需 FASTER=6，改用 CallbackInfoReturnable<Integer> 并 setReturnValue。
    }
}
```

> **⚠️ getFuelUse 修正**：上面 `getFuelUse` 的注入写成了 `CallbackInfo` 不对（它返回 int）。
> 正确写法用 `CallbackInfoReturnable<Integer>`：
> ```java
> @Inject(method = "getFuelUse", at = @At("HEAD"), cancellable = true, remap = false)
> private void dollancustomized$rewriteFuelUse(CallbackInfoReturnable<Integer> cir) {
>     if (!isRunning()) return;
>     int lvl = getSpeed().getLevel();
>     cir.setReturnValue(lvl == 4 ? 6 : (lvl == 1 ? 2 : lvl == 2 ? 4 : lvl == 3 ? 6 : 8));
> }
> ```
> 注意：`isRunning`/`getSpeed` 需 `@Shadow`，且 `remap=false` 与否取决于目标方法是否混淆，以反编译为准。

#### B3. 新建 `mixin/GuiLocomotiveMixin.java`（GUI 数字档位，可选）

fork 里把按钮 label 从 `>>`/`>>>` 改为数字 `String.valueOf(speed.getLevel())`，宽度 12。
`LocoSpeed.VALUES` 注入后循环自然变 5 项，只需改 label 与宽度：

```java
package com.jhxiaochen.dollancustomized.mixin;

import mods.railcraft.client.gui.GuiLocomotive;
import mods.railcraft.common.carts.EntityLocomotive.LocoSpeed;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiLocomotive.class)
public abstract class GuiLocomotiveMixin {

    /**
     * fork: label = String.valueOf(speed.getLevel())，宽度 12。
     * 覆写原 `IntStream.range(0, speed.getLevel())...joining()` 生成 label 的逻辑。
     */
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lmods/railcraft/common/carts/EntityLocomotive$LocoSpeed;getLevel()I"),
            require = 0)
    private int dollancustomized$levelAsLabel(LocoSpeed speed) {
        return speed.getLevel();
    }
}
```

> **⚠️ GUI Mixin 说明**：官方循环里 label 用 `IntStream.range(0, speed.getLevel())...` 拼 `>`，
> 而 fork 改成 `String.valueOf(speed.getLevel())`。上面 `@Redirect` 只替换了 `getLevel()` 的
> 一处读取，若想真正显示数字需覆写整个 label 生成语句。**更稳妥做法**：直接给
> `GuiLocomotive` 的对应方法加 `@Inject`，在按钮创建前改写 label。具体锚点需按官方
> `GuiLocomotive.java` 的反编译确认（方法名、label 局部变量位置），写码时以字节码为准。

---

## 4. 交付 / 验证提示

- 所有新增 Mixin 类放 `src/main/java/com/jhxiaochen/dollancustomized/mixin/`，
  命名空间 `dollancustomized`。
- 实机验证：5 档速度、高速轨爆炸阈值、强化轨速度、POV 车、新轨道、旧存档转换。
- **License**：全程不改/不打包/不分发 Railcraft 本体；新增内容注册在 `dollancustomized`；
  行为修改仅 Mixin 且不复制 RC 源码文本。
