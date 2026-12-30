# kit 图标来源

公开发布的 Melo Music 1.0.0 中，`kit` 只包含以下 drawable：

| 文件 | 来源 | 许可 / 权利 |
| --- | --- | --- |
| `src/main/res/drawable/coui_search.xml` | AndroidX Material Icons Outlined.Search 的矢量路径，带 AOSP 版权头 | Apache-2.0；见 `src/main/resources/META-INF/coui-androidx-LICENSE` |
| `src/main/res/drawable/coui_pop_up_next.xml` | Melo Music 独立绘制的菜单箭头，20dp 圆角描边折线 | 本项目模块 MPL-2.0 声明 |
| `src/main/res/drawable/coui_menu_selection_checkmark.xml` | Melo Music 独立绘制的选择勾，20dp 圆角描边折线 | 本项目模块 MPL-2.0 声明 |
| `src/main/res/drawable/coui_switch_loading.xml` | Melo Music 独立绘制的加载圆弧，20dp 圆角描边 | 本项目模块 MPL-2.0 声明 |

`kit` 已不含 PNG、位图或从手机系统应用提取／派生的图标。历史上游的
厂商图标来源清单不属于本发布版；原说明仅保留在项目外的发布前归档。
应用模块的图标见根目录 `licenses/ICON_SOURCES.txt`：应用入口
`MeloIcons` 使用 Apache-2.0 的 AndroidX Material Icons；播放控制等
自绘矢量依 AGPL-3.0 上游或本项目代码提供。详见 `NOTICE` 与根目录
`licenses/`。
