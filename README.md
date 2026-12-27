# 竞速计时 · RaceClock

**1.1.0** · Minecraft Java 26.2 · Paper · Java 25

为鞘翅飞行、冰船和跑酷等比赛提供赛道管理、个人计时与成绩记录。

[下载本版](https://github.com/liujiarui1112/RaceClock/releases/tag/v1.1.0) · [全部版本](https://github.com/liujiarui1112/RaceClock/releases) · [更新记录](CHANGELOG.md) · [SHA-256](SHA256SUMS.txt)

## 本版内容

加入飞行引导箭头的设置、预览与关闭功能。

| 文件 | 用途 |
| --- | --- |
| [RaceClock-1.1.0-paper26.2.jar](https://github.com/liujiarui1112/RaceClock/releases/download/v1.1.0/RaceClock-1.1.0-paper26.2.jar) | 服务端插件 |
| [RaceClock-1.x-HUD-mc26.2.zip](https://github.com/liujiarui1112/RaceClock/releases/download/v1.1.0/RaceClock-1.x-HUD-mc26.2.zip) | 可选的客户端界面包 |

## 快速开始

停服后把 JAR 放入 Paper 的 `plugins/` 目录，启动服务端。升级时先备份数据目录，移走同名旧版，只保留一份 JAR。

执行 `/raceclock` 查看本版指令。可用 `/raceclock join elytra` 加入飞行大赛，`/raceclock leave` 退出。设置 NPC 入口需要 Citizens。

可选的界面 ZIP 请原样放进客户端 `resourcepacks/` 并启用。只含界面资源，不含音乐。竞速的组合包已包含羊毛比分牌，无需重复启用。

## 设置第一条赛道

管理员需要 `raceclock.admin` 权限。先用 `/raceclock admin elytra wand` 领取工具，选择赛道区域，依次保存 `start`、各个 `checkpoint` 和 `finish`，再执行 `/raceclock admin elytra check` 检查。冰船和跑酷使用 `iceboat` 和 `parkour`。

## 构建

使用 JDK 25 和 Maven 3.9，在仓库根目录执行 `mvn -B package`。产物位于 `target/`。

[仙建 Minecraft 项目目录](https://github.com/liujiarui1112/XAUAT-mod)
