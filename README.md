# PlayerSize

一个轻量的 Paper 插件：让玩家自己调节体型大小（0.1 ~ 10）。

## 功能

- `/size`：弹出 Paper 原生输入对话框，填写 0.1 ~ 10 的数字
- `/size <数值>`：直接设置，例如 `/size 1.5`
- `/size reset`：恢复原体型（1.0）
- 玩家设置自动保存（`plugins/PlayerSize/data.yml`），重新进服自动恢复
- 服务端/客户端不支持对话框时自动回退到聊天输入：点按钮后在聊天栏输入数字即可（30 秒内有效，输入 `cancel` 取消）

## 环境要求

- Paper **26.3+**（使用 Paper 原生 Dialog API，客户端需 1.21.6+）
- Java 21+

## 安装

1. 从 [Releases](../../releases) 下载 `PlayerSize.jar`
2. 放进服务器的 `plugins/` 目录
3. 重启服务器

## 权限

| 权限 | 默认 | 说明 |
| --- | --- | --- |
| `playersize.use` | `true` | 允许使用 `/size` |

## 菜单入口（DeluxeMenus 示例）

```yaml
'size_entry':
  material: SLIME_BALL
  slot: 27
  display_name: '&d调节体型大小'
  lore:
    - '&7点击后输入 &e0.1 ~ 10 &7的数字'
  left_click_commands:
    - '[player] size'
```

> 注意：打开界面的按钮**不要**加 `[close]`，否则会把随后弹出的对话框一起关掉，表现为点了没反应。

## 构建

需要 Maven 3.9+ 与 JDK 21：

```bash
mvn package
```

产物为 `target/PlayerSize.jar`。

推送到 `v*` tag（例如 `v1.0.1`）时，GitHub Actions 会自动构建并发布 Release。

## 实现说明

- 体型通过 `Attribute.SCALE` 的 `setBaseValue` 调节
- 输入框使用 `io.papermc.paper.dialog.Dialog`，提交按钮通过 `DialogAction.customClick` 回调读取输入值
- 数据保存在 `plugins/PlayerSize/data.yml`，键为玩家 UUID

## 注意

- 体型变大后玩家碰撞箱也会变大，卡在狭窄处时用 `/size reset` 恢复。
- 0.1 ~ 10 的范围在代码里硬性限制。
