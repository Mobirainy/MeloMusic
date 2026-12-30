# kit 图像资源来源（1.0.0 发布版）

公开发布的 1.0.0 已从 kit 移除全部位图 PNG 与厂商系统提取图标。

目前 kit 仅有的图像资源为 `src/main/res/drawable/` 下的 4 个 VectorDrawable：

- `coui_search.xml`：AndroidX Material Icons Outlined.Search，Copyright 2025
  The Android Open Source Project，Apache-2.0（保留文件头与
  `src/main/resources/META-INF/coui-androidx-LICENSE`）。这是开源图标库素材，
  不是手机厂商提取物。
- `coui_pop_up_next.xml`、`coui_menu_selection_checkmark.xml`、
  `coui_switch_loading.xml`：Melo Music 独立绘制的简单几何图标，分别表示
  菜单提示箭头、选择勾选、加载中；不来自任何手机厂商 APK 或系统包。

没有任何 ColorOS、OPPO、OnePlus、realme、Heytap 或其它设备厂商的资源
进入本发布版。完整说明见 `NOTICE`、`ICON_SOURCES.md` 及根目录
`licenses/ICON_SOURCES.txt`、`licenses/NOTICE.txt`。

历史版本曾记录过的 `coui_switch_loading.png` 及原厂 `switch_loading`
条目已随清理删除，不再随本模块分发。
