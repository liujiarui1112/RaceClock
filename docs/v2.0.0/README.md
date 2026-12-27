# 竞速计时 · RaceClock 2.0.0

[各版文档](../README.md) · [本版发布页](https://github.com/liujiarui1112/RaceClock/releases/tag/v2.0.0) · [本版仓库说明](https://github.com/liujiarui1112/RaceClock/blob/v2.0.0/README.md)

整合竞速排行榜与心跳水立方，使用公共模块管理入口、传送和复原。

> 原手册中的文件名沿用当时的打包方式。安装时请以本版发布页的文件为准，公开的界面包不含音乐。

以下步骤整理自[本版 README](https://github.com/liujiarui1112/RaceClock/blob/v2.0.0/README.md)。归档中未找到这版的独立手册。

## 快速开始

停服后把 JAR 放入 Paper 的 `plugins/` 目录，启动服务端。升级时先备份数据目录，移走同名旧版，只保留一份 JAR。

执行 `/raceclock` 查看本版指令。可用 `/raceclock join elytra` 加入飞行大赛，`/raceclock leave` 退出。设置 NPC 入口需要 Citizens。

可选的界面 ZIP 请原样放进客户端 `resourcepacks/` 并启用。只含界面资源，不含音乐。竞速的组合包已包含羊毛比分牌，无需重复启用。

## 设置第一条赛道

管理员需要 `raceclock.admin` 权限。先用 `/raceclock admin elytra wand` 领取工具，选择赛道区域，依次保存 `start`、各个 `checkpoint` 和 `finish`，再执行 `/raceclock admin elytra check` 检查。冰船和跑酷使用 `iceboat` 和 `parkour`。

本版还支持 `watercube`。计时和排行在同一插件中运行，升级前移走独立的 RaceRankings，保留原有成绩与恢复数据。
