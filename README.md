# BWG Terrain Ratio

控制 **Oh The Biomes We've Gone（BWG）** 地形与**原版地形**在主世界的生成比例。

* Minecraft **1.20.1** / Fabric
* 依赖：Fabric API、**TerraBlender 3.0.1.x**（BWG 本身也依赖它）
* 可选：BWG（没装 BWG 时模组会静默不做事）

改一个数字就行：`config/bwg-terrain-ratio.json` 里的 `bwg_share`。
`0.3` = 约 30% 的地表是 BWG 地形，70% 是原版地形。

---

## 它是怎么做到的

BWG 在 1.20.1 里通过 **TerraBlender** 注册了 **3 个主世界 region**（`biomeswevegone:region_0/1/2`），
每个 region 带一个权重（来自 BWG 自己的配置 `region_1_weight` 等）。原版地形则对应
`minecraft:overworld` 这个 region（TerraBlender 默认权重 **10**）。

TerraBlender 在 `terrablender.worldgen.noise.InitialLayer` 的构造方法里，把所有 region 按权重做成一张
加权随机表，然后给每个坐标抽一个 region 下标，生成一张「唯一性噪声」（`LayeredNoiseUtil.uniqueness`）。
区块取群系时（`MixinParameterList#findValuePositional`）就用这个下标去选对应的群系参数表（RTree）。

所以：**权重 ≈ 面积占比**。默认 3×10 : 10，BWG 其实占了约 75% 的地表 —— 这正是很多人想调低的场景。

本模组用 Mixin 拦截 `terrablender.api.Region#getWeight()`，返回按目标比例重新分配后的权重：

```
BWG 组   ->  share × 10000
其它组   ->  (1 - share) × 10000
```

两组内部都按**各自原来的比例**再分摊（用最大余额法保证总和精确、且该有份的 region 不会被
四舍五入成 0）。所以：

* 只改 BWG 与其它地形之间的比例；
* 不会打乱其它群系 mod 彼此之间的比例；
* BWG 内部 3 个 region 的相对比例默认保持不变（可用 `per_region_multipliers` 微调）。

权重只在**进入世界时**被 TerraBlender 读一次（`LevelUtils.initializeOnServerStart`），
所以没有逐区块的性能开销。

---

## 安装

1. 装好 Fabric Loader（1.20.1）+ Fabric API；
2. 装 TerraBlender 3.0.1.x（BWG 的必需前置）；
3. 装 BWG；
4. 把 `bwg-terrain-ratio-1.0.0.jar` 放进 `mods/`。

首次启动会生成 `config/bwg-terrain-ratio.json`。

---

## 配置

`config/bwg-terrain-ratio.json`：

| 字段 | 说明 |
| --- | --- |
| `enabled` | 总开关。`false` 时完全不改任何权重。 |
| `bwg_share` | **核心**。BWG 地形占主世界地表面积的比例，`0.0 ~ 1.0`。`0` = 纯原版，`1` = 几乎全 BWG。 |
| `namespaces` | 算作「BWG」的命名空间，默认 `["biomeswevegone"]`。 |
| `per_region_multipliers` | 可选，BWG 内部各 region 的倍数。`{"biomeswevegone:region_0": 2.0}` = 该 region 面积翻倍。 |
| `precision` | 权重换算总量，默认 10000，一般不用动。 |
| `log_weights` | 进世界时在日志里打印「原始权重 -> 新权重」表格。 |

常见配法：

```jsonc
// 想要「原版为主，偶尔出现 BWG」
"bwg_share": 0.15

// 一半一半
"bwg_share": 0.5

// 只保留原版地形（开存档看原版长得什么样，或做对比）
"bwg_share": 0.0

// 让 region_0 那一套 BWG 群系更常见
"per_region_multipliers": { "biomeswevegone:region_0": 2.0 }
```

> 写成 `30` 而不是 `0.3` 也会被自动按百分比处理（日志里会有提示）。

---

## 命令

| 命令 | 作用 |
| --- | --- |
| `/bwgratio` | 显示生效比例、每个 region 的「原始 -> 新」权重和占比 |
| `/bwgratio reload` | 重新读配置（需要 OP / 权限等级 2） |

`reload` 只影响**之后重新进入**的世界；当前已加载世界的权重已经算好了。

---

## 语言

`/bwgratio` 的输出走 Minecraft 翻译键，跟随**客户端语言**：

* `assets/bwg_terrain_ratio/lang/zh_cn.json` — 简体中文
* `assets/bwg_terrain_ratio/lang/en_us.json` — English

想加别的语言，复制 `en_us.json` 改名成对应的语言代码（如 `ja_jp.json`）翻译即可。
装了 ModMenu 的话，模组列表里的名字和简介也会跟着语言变（`modmenu.nameTranslation.*` / `modmenu.descriptionTranslation.*`）。

几点说明：

* 配置文件里的 `_readme` 说明和游戏日志**仍然是中文**（面向服主/调试用）。
* 语言只影响显示，不影响生成结果 —— 存档的群系分布由权重决定，与客户端语言无关。
* 如果玩家用**没装本模组**的客户端连服务器，`/bwgratio` 会显示原始翻译键名（翻译键是客户端解析的）。

---

## 注意事项（重要）

* **已生成的区块不会改变**。比例只作用于之后新生成的区块，想干净地看效果就开新世界。
* **这是「大块区域」的比例，不是逐方块混合**。TerraBlender 的噪声以 25×25 的基础网格为单位，
  再经过若干层 zoom 平滑，所以 BWG 和原版是成片分布的，边界是渐变过渡的；
  在小范围（比如几百格）里抽样，占比会有明显波动，看整张地图才准。
* **区域大小**由 TerraBlender 自己的配置 `config/terrablender.toml` 里的
  `overworld_region_size`（默认 3）决定，与本模组无关。想让它更细碎就调小，但只会改变
  统计波动，不改变总比例。
* 同时装了 Terralith / Biomes O' Plenty 等**同样使用 TerraBlender** 的群系 mod 时，
  它们会按各自原有权重分剩下的 `1 - bwg_share`，彼此比例不变。
  `bwg_share` 是「BWG 占所有 region 权重」的份额。
* 只处理**主世界**（BWG 也只注册主世界 region）。
* BWG 自己的配置里把某个 region 权重设成 0（关掉它）时，本模组**不会**把它救回来，
  仍然保持 0。
* 建议改比例前备份存档。

---

## 构建

### 云端构建（GitHub Actions，本机什么都不用装）

工程里已经带好了 `.github/workflows/build.yml`（JDK 17 + Gradle 8.6 + 上传 jar）。

1. 注册 GitHub 账号，新建一个 **Public** 仓库（公开仓库的 Actions 不限额）。
2. 把 `bwg-terrain-ratio` 文件夹里的**内容**（`build.gradle`、`settings.gradle`、`gradle.properties`、
   `src`、`.github`）上传到仓库**根目录** —— 注意是「文件夹里的内容」，不是这个文件夹本身，
   否则仓库里会多一层 `bwg-terrain-ratio/build.gradle`，构建会失败。
   - 网页方式：仓库页 → `Add file` → `Upload files` → 把文件和文件夹拖进去 → `Commit changes`
   - 或 GitHub Desktop 克隆空仓库后把内容复制进去再 `push`
3. 推到 `main` 后自动开始构建：仓库顶部 **Actions** → 左侧 `Build mod jar` → 等它变成绿勾（5～10 分钟）。
4. 点进那次运行，页面底部 **Artifacts** → 下载 `bwg-terrain-ratio.zip` → 解压得到
   `bwg-terrain-ratio-1.0.0.jar` → 丢进 `mods/`。

失败的话把 Actions 里那一步的红色日志发出来即可。改代码后再 push 会自动重编。

### 本地构建

需要 **JDK 17**（Java 24 不行，Gradle 8.6 跑不起来）。

```bash
# 方式一：IDEA 直接打开本目录，等 Gradle 同步完，运行 gradle 的 build 任务
# 方式二：命令行（本机需已装 Gradle 8.x）
gradle build
```

产物：`build/libs/bwg-terrain-ratio-1.0.0.jar`（`-dev` 后缀的是开发用，别放进 mods）。

说明：

* 工程里**没有** Gradle wrapper 的 jar，所以没有 `./gradlew`；用 IDEA 或本机 Gradle 即可，
  也可以先跑一次 `gradle wrapper` 生成。
* 首次构建要联网下载 Minecraft / Yarn / Fabric 依赖。国内网络可在 `build.gradle`
  里放开被注释掉的阿里云镜像。
* 本模组**不在编译期依赖 TerraBlender**：只用 Mixin + 反射碰它三个东西
  （`Regions.get`、`Region#getName`、`Region#weight` 字段），
  所以构建时不需要额外配置 TerraBlender 的 maven 仓库。

---

## 目录结构

```
src/main/java/com/bwgratio/
├── BwgTerrainRatio.java            入口：读配置、注册命令
├── config/RatioConfig.java         配置读写与清洗（含默认 json 模板）
├── core/TbBridge.java              对 TerraBlender 的反射桥
├── core/RatioEngine.java           比例换算核心（加权分配、快照、日志）
├── command/RatioCommand.java       /bwgratio 命令（文字走语言文件）
└── mixin/RegionWeightMixin.java    拦截 Region#getWeight()

src/main/resources/
├── fabric.mod.json
├── bwg_terrain_ratio.mixins.json
└── assets/bwg_terrain_ratio/lang/  zh_cn.json、en_us.json

.github/workflows/build.yml       云端构建（推上去自动出 jar）
```

## 排查

* 日志里搜 `地形比例`：能看到目标和实际的权重表。
* `/bwgratio` 显示「未生效」：通常是 TerraBlender / BWG 没装，或者还没生成过地形。
* 日志里出现 `无法与 TerraBlender 对接`：TerraBlender 版本差异太大（本模组按 3.0.1.x 的
  内部结构写），需要更新 `TbBridge`。
* 比例看起来不对：先确认是不是在**新世界/新区域**观察，再看整张地图的比例。

## 许可

MIT。
