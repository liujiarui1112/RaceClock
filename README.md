# 竞速计时 · RaceClock

**1.0.2** · Minecraft Java 26.2 · Paper · Java 25

为鞘翅飞行、冰船和跑酷等比赛提供赛道管理、个人计时与成绩记录。

[下载本版](https://github.com/liujiarui1112/RaceClock/releases/tag/v1.0.2) · [全部版本](https://github.com/liujiarui1112/RaceClock/releases) · [更新记录](CHANGELOG.md) · [SHA-256](SHA256SUMS.txt)

## 本版内容

增加冰船起点朝向设置，改善起跑前的船只朝向控制。

| 文件 | 用途 |
| --- | --- |
| [RaceClock-1.0.2-paper26.2.jar](https://github.com/liujiarui1112/RaceClock/releases/download/v1.0.2/RaceClock-1.0.2-paper26.2.jar) | 服务端插件 |
| [RaceClock-1.x-HUD-mc26.2.zip](https://github.com/liujiarui1112/RaceClock/releases/download/v1.0.2/RaceClock-1.x-HUD-mc26.2.zip) | 可选的客户端界面包 |

## 快速开始

停服后把 JAR 放入 Paper 的 `plugins/` 目录，启动服务端。升级时先备份数据目录，移走同名旧版，只保留一份 JAR。

执行 `/raceclock` 查看本版指令。可用 `/raceclock join elytra` 加入飞行大赛，`/raceclock leave` 退出。设置 NPC 入口需要 Citizens。

可选的界面 ZIP 请原样放进客户端 `resourcepacks/` 并启用。只含界面资源，不含音乐。竞速的组合包已包含羊毛比分牌，无需重复启用。

## 安装

1. 停止 目标子服，把 `RaceClock-1.0.2-paper26.2.jar` 放进该 Paper 子服的 `plugins/`。升级时先移走旧 RaceClock JAR，保留 `plugins/RaceClock/` 数据目录及已有的 Citizens 和 WoolClash。启动后确认控制台显示启用了 `RaceClock v1.0.2`。
2. 下载本页随附的 HUD 界面包，放入客户端 `resourcepacks/` 并启用。
3. 进服输入 `/raceclock hud neon` 显示霓虹计时器。使用原版界面的玩家可用 `/raceclock hud text`。玩家的选择会保存。所有客户端都已启用合并包时，服管可把 `plugins/RaceClock/config.yml` 的 `hud.default` 设为 `neon`，重启后为尚未选择样式的玩家默认启用霓虹 HUD。

合并包沿用了 WoolClash 的透明白色 BossBar 底图。该客户端上的其他白色 BossBar 也会使用透明底图。

## 设置玩法入口

三个玩法编号分别是 `elytra`（飞行大赛）、`iceboat`（冰船狂飙）、`parkour`（跑酷王国）。服管账号需要 `raceclock.admin`。普通玩家默认拥有 `raceclock.play`。

走到入口位置，以飞行大赛为例执行 `/raceclock admin elytra npc set`。重复执行会把 NPC 移到当前位置。使用 `/raceclock admin elytra npc remove` 移除入口。另两个入口按同样方式换用对应编号。玩家右键 NPC 或用 `/raceclock join elytra` 等命令加入。

## 框选飞行和冰船赛道

1. 执行 `/raceclock admin elytra wand` 领取下界合金选点斧并放在主手。冰船赛道把命令中的 `elytra` 换成 `iceboat`。
2. 左键点第一角，右键点第二角。两个被选中的方块均包含在范围内。要选冰面或地板上方的空气格，蹲下点地板的顶面，斧头会选择被点击面外侧一格。
3. 用下表里的命令保存。设置下一个区域时重新点两角。也可以站在两个角的脚部方块上，分别执行 `/raceclock admin elytra pos1` 和 `/raceclock admin elytra pos2`。

| 区域或操作 | 飞行大赛示例 |
| --- | --- |
| 选完起点两角 | `/raceclock admin elytra start` |
| 重新选角，为队列追加一个检查点 | `/raceclock admin elytra checkpoint add` |
| 重新选角，替换检查点 2 | `/raceclock admin elytra checkpoint set 2` |
| 把原检查点 3 移到第 1 位 | `/raceclock admin elytra checkpoint move 3 1` |
| 删除检查点 2，后续编号自动前移 | `/raceclock admin elytra checkpoint remove 2` |
| 查看检查点的先后顺序和坐标 | `/raceclock admin elytra checkpoint list` |
| 重新选角，保存终点 | `/raceclock admin elytra finish` |
| 查看配置和入口检查结果 | `/raceclock admin elytra check` |

起点、检查点和终点应在同一个世界且互不重叠。检查点和终点可在宽度和高度方向覆盖整条通道。冰船的起点选在冰面上方供船体占用的空间，给两侧留出转向距离。多人起点须能为每名玩家分配水平距离大于两格的出生位置。建议用两名以上的普通玩家在目标赛道试跑一次，核对出生位置、每道检查点和你的领地插件权限。

设置冰船出发方向时，面向赛道前方，执行 `/raceclock admin iceboat facing`。指令记录水平朝向，下次开赛时玩家和赛船统一朝向。用 `facing show` 查看，用 `facing reset` 恢复自动朝向。也可在 `facing` 后填角度，0° 朝南、90° 朝西、180° 朝北、-90° 朝东。

## 设置跑酷王国

执行 `/raceclock admin parkour wand` 并把选点斧放在主手，左键或右键点一下要绑定的压力板，再执行相应的保存命令。每保存一块板后重新点选下一块。也可用准星对准压力板直接保存。

起点和终点可使用普通压力板，检查点用轻质测重压力板（金质）。起点板旁留出可安全站立的位置，NPC 会把玩家送到那里，玩家踏上起点板时开表。

| 对准的板 | 保存命令 |
| --- | --- |
| 起点板 | `/raceclock admin parkour start` |
| 下一个金质检查点板 | `/raceclock admin parkour checkpoint add` |
| 用新板替换检查点 2 | `/raceclock admin parkour checkpoint set 2` |
| 终点板 | `/raceclock admin parkour finish` |

用 `/raceclock admin parkour check` 检查板型、坐标和设置。修改编号或删除检查点时，沿用上面的 `checkpoint move`、`checkpoint remove` 和 `checkpoint list`。比赛中发光的是该玩家下一块要踩的板。完成全部金板后高亮终点。

## 参赛和结算

- 飞行和冰船加入后看到「单人模式」「多人模式」「退出游戏」。单人立即进起点倒计时。多人按 2–3 人 30 秒、4–5 人 20 秒、6–7 人 15 秒、8 人起 10 秒等待。人数变化只能缩短已启动的倒计时，降到 1 人时重置为等待状态。起点容量不足时保留队列。
- 飞行、冰船传到起点后倒数 10 秒再开表。冰船倒计时期间玩家留在座位上，可以转动视角，船保持原位和出发方向，到点即可驾驶。过点错序或提前撞终点时暂停并回拉，恢复后继续累计时间。参赛者只能破坏自己的赛船，拆船后可重新放置。
- 跑酷踩起点板就开表，右键回档书回到最近的有效金板。还没通过金板时回起点。回档期间计时继续。
- 有效完赛时，聊天栏显示本次用时和该玩法的个人最好用时，顶部计时器停在本局最终读数。发生过跳点的局仍可走完整条赛道并查看本次用时，个人最好成绩按无跳点的有效完赛统计。
- 完赛后点「返回入口」或用 `/raceclock return` 可立即回 NPC。点「退出游戏」或用 `/raceclock leave` 原地关闭结算。两种操作都关闭顶部计时器。飞行和冰船从本人完赛起 30 秒自动返回，跑酷为 60 秒。
- 候场、倒计时或比赛中用 `/raceclock leave` 则结束本局并返回入口。改用另一个玩法的入口时立刻切换，旧局未完成的计时作废，已完成的个人最好成绩保留。

## 数据与备份

成绩文件是 `plugins/RaceClock/best-times.json`。按 `gameId` 和 `playerUuid` 区分，每种玩法每个玩家只有一条最好记录。`bestTimeMs` 为整数毫秒，`achievedAt` 为 UTC ISO 8601 时间。后续记分板可读取下面的版本化结构。

```json
{
  "schemaVersion": 1,
  "bestTimes": [
    {
      "gameId": "iceboat",
      "playerUuid": "9ab067ac-fb75-42a7-999b-7e31dee17e07",
      "playerName": "ExamplePlayer",
      "bestTimeMs": 33071,
      "achievedAt": "2026-12-14T04:10:00Z"
    }
  ]
}
```

`plugins/RaceClock/config.yml` 保存场地、NPC UUID、备用返场位置及 HUD 选择。`plugins/RaceClock/recovery/` 保存未完成恢复的玩家快照。升级插件时保留整个 `plugins/RaceClock/` 数据目录。

## 构建

使用 JDK 25 和 Maven 3.9，在仓库根目录执行 `mvn -B package`。产物位于 `target/`。

[仙建 Minecraft 项目目录](https://github.com/liujiarui1112/XAUAT-mod)
