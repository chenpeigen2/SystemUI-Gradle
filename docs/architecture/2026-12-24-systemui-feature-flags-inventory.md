# SystemUI 全量 Feature Flags 清单与可开启性分析

> 生成日期：2026-12-24。数据源：`libs/runtime/jars/systemui-flags.jar` 的 `com.android.systemui.Flags`（368 个布尔 flag，1:1 对应 368 个 `FLAG_*` aconfig 常量）+ 全仓源码方法调用与 `FLAG_*` 常量引用扫描。

## 1. 两套 flag 体系与开启方式

### 1.1 `com.android.systemui.Flags`（Aconfig 编译期常量，共 368 个）

- **368 个全部是编译期 `iconst_0`/`iconst_1` 常量方法**（`libs/runtime/jars/systemui-flags.jar`），所以技术上**368 个都能改开或改关**——直接通过 `uv run python tools/package_flags_jar_patched.py --input <jar> --output <out.jar> --patch 方法名=true|false`（可重复多个 `--patch`）生成并提交 `libs/runtime/jars/systemui-flags.jar`，普通 `./gradlew :app:assembleDebug` 即可生效（无需临时替换脚本）。
- **与 Pixel 10 ROM（`CE4A.260930.018`）对齐（2026-12-24 追加）**：原始 Soong jar 与官方 ROM 的 368 个 `Flags` 常量只有 2 个非刻意差异（`gateUnlockedScreenOffOnControl` 与 `notificationBackgroundTintOptimization`，Soong `true` / ROM `false`）。按用户规则，**357 个非刻意 flag 已全部 100% 对齐官方 ROM 默认值，11 个刻意打开的 flag 保持 `true`**（详见下条及 issue 文档 2026-12-24 追加三）。
- **但开启是否有效果/是否安全分 4 类**：
  1. **源码有引用、非调试开关（可改开，需验证）**：默认 false 且源码引用文件数 > 0 的共 174 个。其中已补丁进并提交到 `libs/runtime/jars/systemui-flags.jar` 保持 `true` 的**刻意开启项共 11 个**：6 个 Dual Shade/Flexiglass 与 bouncer 补丁 flag（`dualShade` 及 5 个表中标 ★补丁开 的项）与 5 个通知相关 flag（下表标 ★通知补丁开：`dualShadePinnedHunFix`、`fixDualShadeNsslAlphaOverlap`、`notificationMarkHunSeen`、`notificationAddXOnHoverToDismiss`、`notificationXButtonClipFix`）；此外 `gateUnlockedScreenOffOnControl` 和 `notificationBackgroundTintOptimization` 两项原本为 true 已按 ROM 对齐为 false（下表备注注明）。其余可逐个/分批开启测试。
  2. **源码零引用（33 个）**：源码里既没调用方法也没用 `FLAG_*` 常量（也不排除通过 aconfig `DeviceConfig` 服务端间接读取，但 SystemUI 代码内不引用），在 SystemUI 里开启基本无效果。
  3. **调试/日志/协程陷阱（不建议开）**：如 `do_not_use_run_blocking`（阻塞主线程模型）、`do_not_use_immediate_coroutine_dispatcher`、`notification_debug_drawing`（调试绘制）、`enable_layout_tracing`、`notification_developer_logging`、`example_flag`、`enforce_value_animator_trace_name`、`sysui_teamfood` 等。
  4. **包装层已隐式生效**：如 `mediaControlsInCompose()` jar 返回 false，但 `MediaControlsInComposeFlag.isEnabled = mediaControlsInCompose() || SceneContainerFlag.isEnabled`，因 `scene_container` 已开，其功能在运行时**已经生效**。

### 1.2 `FeatureFlagsClassic`（`com.android.systemui.flags.Flags`，56 个，运行期 adb 可改）

- 在 `DEBUGGABLE` 构建上使用 `FeatureFlagsClassicDebug`，官方支持运行期覆盖（`FeatureFlagsClassicDebug.java` 注释）：
  - `adb shell cmd statusbar flag <id> <on|off|toggle|erase>`
  - `adb shell am broadcast -a com.android.systemui.action.SET_FLAG --es name <flag_name> [--ez value true|false]`（不带 `--ez value` 恢复默认；`FeatureFlagsClassicDebug.handleSetFlag` 实测读取 extra `name`/`value`，注释里的 `--ei id` 已过时；建议外层包 `timeout 8`，切勿裸跑不带参数的 `cmd statusbar flag`）。
- ⚠️ **实测踩坑**：本次执行**不带参数**的裸 `cmd statusbar flag` 导致 `system_server` 与 SystemUI binder 卡死、模拟器无响应（已冷重启恢复并重新挂载 Dual+Flexiglass 构建）。若使用请务必：**带全 `<id> <on|off|toggle|erase>` 参数 + 外层 `timeout` 保护**，或优先用 `am broadcast` 小步验证。另 `releasedFlag` 在 release 构建锁死默认值。

## 2. `FeatureFlagsClassic` 56 个条目完整列表

| 字段名 | `<id>`（flag 名称） | 工厂类型 |
|---|---|---|
| `NULL_FLAG` | `null_flag` | unreleasedFlag |
| `NOTIFICATION_DRAG_TO_CONTENTS` | `notification_drag_to_contents` | resourceBooleanFlag |
| `NEW_UNLOCK_SWIPE_ANIMATION` | `new_unlock_swipe_animation` | releasedFlag |
| `CHARGING_RIPPLE` | `charging_ripple` | resourceBooleanFlag |
| `BIOMETRICS_ANIMATION_REVAMP` | `biometrics_animation_revamp` | unreleasedFlag |
| `ENABLE_WALLET_CONTEXTUAL_LOYALTY_CARDS` | `enable_wallet_contextual_loyalty_cards` | releasedFlag |
| `WALLPAPER_FULLSCREEN_PREVIEW` | `wallpaper_fullscreen_preview` | releasedFlag |
| `WALLPAPER_PICKER_UI_FOR_AIWP` | `wallpaper_picker_ui_for_aiwp` | releasedFlag |
| `WALLPAPER_PICKER_PAGE_TRANSITIONS` | `wallpaper_picker_page_transitions` | releasedFlag |
| `WALLPAPER_PICKER_GRID_APPLY_BUTTON` | `wallpaper_picker_grid_apply_button` | unreleasedFlag |
| `WALLPAPER_PICKER_PREVIEW_ANIMATION` | `wallpaper_picker_preview_animation` | releasedFlag |
| `POWER_MENU_LITE` | `power_menu_lite` | releasedFlag |
| `SMARTSPACE_SHARED_ELEMENT_TRANSITION_ENABLED` | `smartspace_shared_element_transition_enabled` | releasedFlag |
| `HIDE_SMARTSPACE_ON_DREAM_OVERLAY` | `hide_smartspace_on_dream_overlay` | releasedFlag |
| `SHOW_WEATHER_COMPLICATION_ON_DREAM_OVERLAY` | `show_weather_complication_on_dream_overlay` | releasedFlag |
| `PEOPLE_TILE` | `people_tile` | resourceBooleanFlag |
| `QS_USER_DETAIL_SHORTCUT` | `qs_user_detail_shortcut` | resourceBooleanFlag |
| `FULL_SCREEN_USER_SWITCHER` | `full_screen_user_switcher` | resourceBooleanFlag |
| `QS_SECONDARY_DATA_SUB_INFO` | `qs_secondary_data_sub_info` | releasedFlag |
| `ENABLE_NEW_QS_EDIT_MODE` | `enable_new_qs_edit_mode` | unreleasedFlag |
| `ROAMING_INDICATOR_VIA_DISPLAY_INFO` | `roaming_indicator_via_display_info` | releasedFlag |
| `INCOMPATIBLE_CHARGING_BATTERY_ICON` | `incompatible_charging_battery_icon` | releasedFlag |
| `NEW_SHADE_CARRIER_GROUP_MOBILE_ICONS` | `new_shade_carrier_group_mobile_icons` | releasedFlag |
| `MONET` | `monet` | resourceBooleanFlag |
| `REGION_SAMPLING` | `region_sampling` | unreleasedFlag |
| `SCREEN_CONTENTS_TRANSLATION` | `screen_contents_translation` | unreleasedFlag |
| `MONOCHROMATIC_THEME` | `monochromatic` | releasedFlag |
| `COLOR_FIDELITY` | `color_fidelity` | unreleasedFlag |
| `SIMULATE_DOCK_THROUGH_CHARGING` | `simulate_dock_through_charging` | releasedFlag |
| `ALWAYS_SHOW_HOME_CONTROLS_ON_DREAMS` | `always_show_home_controls_on_dreams` | releasedFlag |
| `LOCKSCREEN_ENABLE_LANDSCAPE` | `lockscreen.enable_landscape` | unreleasedFlag |
| `WM_ENABLE_PREDICTIVE_BACK_ANIM` | `persist.wm.debug.predictive_back_anim` | sysPropBooleanFlag |
| `WM_ALWAYS_ENFORCE_PREDICTIVE_BACK` | `persist.wm.debug.predictive_back_always_enforce` | sysPropBooleanFlag |
| `SCREENSHOT_APP_CLIPS` | `screenshot_app_clips` | releasedFlag |
| `QUICK_TAP_IN_PCC` | `quick_tap_in_pcc` | releasedFlag |
| `QUICK_TAP_FLOW_FRAMEWORK` | `quick_tap_flow_framework` | unreleasedFlag |
| `CLIPBOARD_REMOTE_BEHAVIOR` | `clipboard_remote_behavior` | releasedFlag |
| `NOTE_TASKS` | `keycode_flag` | releasedFlag |
| `TRACK_STYLUS_EVER_USED` | `track_stylus_ever_used` | releasedFlag |
| `ENABLE_STYLUS_CHARGING_UI` | `enable_stylus_charging_ui` | releasedFlag |
| `ENABLE_USI_BATTERY_NOTIFICATIONS` | `enable_usi_battery_notifications` | releasedFlag |
| `ENABLE_STYLUS_EDUCATION` | `enable_stylus_education` | releasedFlag |
| `WARN_ON_BLOCKING_BINDER_TRANSACTIONS` | `warn_on_blocking_binder_transactions` | unreleasedFlag |
| `USER_TRACKER_BACKGROUND_CALLBACKS` | `user_tracker_background_callbacks` | unreleasedFlag |
| `EXPERIMENTAL_FLAG` | `exp_flag_release` | unreleasedFlag |
| `SHORTCUT_LIST_SEARCH_LAYOUT` | `shortcut_list_search_layout` | releasedFlag |
| `KEYBOARD_BACKLIGHT_INDICATOR` | `keyboard_backlight_indicator` | releasedFlag |
| `SPLIT_SHADE_SUBPIXEL_OPTIMIZATION` | `split_shade_subpixel_optimization` | unreleasedFlag |
| `USE_NEW_ACTIVITY_STARTER` | `use_new_activity_starter` | releasedFlag |
| `BIGPICTURE_NOTIFICATION_LAZY_LOADING` | `bigpicture_notification_lazy_loading` | unreleasedFlag |
| `ENABLE_NEW_PRIVACY_DIALOG` | `enable_new_privacy_dialog` | releasedFlag |
| `DECOUPLE_REMOTE_INPUT_DELEGATE_AND_CALLBACK_UPDATE` | `decouple_remote_input_delegate_and_callback_update` | unreleasedFlag |
| `ENABLE_CLOCK_KEYGUARD_PRESENTATION` | `enable_clock_keyguard_presentation` | releasedFlag |
| `SHARE_WIFI_QS_BUTTON` | `share_wifi_qs_button` | releasedFlag |
| `BLUETOOTH_QS_TILE_DIALOG` | `bluetooth_qs_tile_dialog` | releasedFlag |
| `COMMUNAL_SERVICE_ENABLED` | `communal_service_enabled` | resourceBooleanFlag |

## 3. `com.android.systemui.Flags` 368 个完整列表（按功能域分类）

### 1. Shade / QS / 通知面板分离（56 个：默认开 24 / 默认关 32）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `animateShadeLsAlpha` | `animate_shade_ls_alpha` | true | 1 | 默认开 |
| `blockShadeOnLockscreenDuringProvisioning` | `block_shade_on_lockscreen_during_provisioning` | false | 0 | 零引用 |
| `clockModernizationShadeHeader` | `clock_modernization_shade_header` | true | 1 | 默认开 |
| `desktopEffectsQsTile` | `desktop_effects_qs_tile` | false | 0 | 零引用/桌面专用 |
| `dualShade` | `dual_shade` | false | 2 | ★补丁开 |
| `dualShadeNsslExpansionFix` | `dual_shade_nssl_expansion_fix` | true | 1 | 默认开 |
| `dualShadePinnedHunFix` | `dual_shade_pinned_hun_fix` | false | 1 | 仅1处引用 ★通知补丁开 |
| `enableNoteQsTile` | `enable_note_qs_tile` | true | 1 | 默认开 |
| `enableQsTileTooltips` | `enable_qs_tile_tooltips` | true | 1 | 默认开 |
| `expandQsBypassEnabled` | `expand_qs_bypass_enabled` | false | 2 |  |
| `fixDualShadeNsslAlphaOverlap` | `fix_dual_shade_nssl_alpha_overlap` | false | 1 | 仅1处引用 ★通知补丁开 |
| `fixNsslBlockingQs` | `fix_nssl_blocking_qs` | true | 1 | 默认开 |
| `hsuQsChanges` | `hsu_qs_changes` | true | 7 | 默认开/桌面专用 |
| `hsuQsDisableSettingsIconOnDetailPanels` | `hsu_qs_disable_settings_icon_on_detail_panels` | true | 1 | 默认开/桌面专用 |
| `largeScreenQsInlinePowerMenu` | `large_screen_qs_inline_power_menu` | false | 1 | 仅1处引用 |
| `notifFocusableWithQsOpen` | `notif_focusable_with_qs_open` | false | 3 |  |
| `notificationEmptyShadeInCompose` | `notification_empty_shade_in_compose` | true | 1 | 默认开 |
| `notificationPanelAnimateSize` | `notification_panel_animate_size` | false | 1 | 仅1处引用 |
| `notificationShadeBlur` | `notification_shade_blur` | true | 22 | 默认开 |
| `notificationShadeUiThread` | `notification_shade_ui_thread` | false | 0 | 零引用 |
| `nsslTouchDispatchFix` | `nssl_touch_dispatch_fix` | true | 1 | 默认开 |
| `nsslUnclippedSinglePassRendering` | `nssl_unclipped_single_pass_rendering` | false | 3 |  |
| `predictiveBackAnimateShade` | `predictive_back_animate_shade` | false | 2 |  |
| `qsCameraTile` | `qs_camera_tile` | false | 2 |  |
| `qsCastTileFilterMediaProjection` | `qs_cast_tile_filter_media_projection` | true | 1 | 默认开 |
| `qsCastTileHsumFix` | `qs_cast_tile_hsum_fix` | false | 1 | 桌面专用/仅1处引用 |
| `qsCastTileSkipWifiCheck` | `qs_cast_tile_skip_wifi_check` | true | 1 | 默认开 |
| `qsEditModeFocusFixes` | `qs_edit_mode_focus_fixes` | true | 1 | 默认开 |
| `qsEditModeHoverFixes` | `qs_edit_mode_hover_fixes` | true | 1 | 默认开 |
| `qsEditModeTooltipHoverDismiss` | `qs_edit_mode_tooltip_hover_dismiss` | false | 1 | 仅1处引用 |
| `qsImeTile` | `qs_ime_tile` | true | 1 | 默认开 |
| `qsImmediateMouseDrag` | `qs_immediate_mouse_drag` | true | 1 | 默认开 |
| `qsInterceptMouseClicks` | `qs_intercept_mouse_clicks` | false | 2 |  |
| `qsLayoutMode` | `qs_layout_mode` | false | 1 | 仅1处引用 |
| `qsNewTiles` | `qs_new_tiles` | false | 1 | 仅1处引用 |
| `qsNewTilesFuture` | `qs_new_tiles_future` | false | 1 | 仅1处引用 |
| `qsSecurityDialogUseThemedContext` | `qs_security_dialog_use_themed_context` | true | 1 | 默认开 |
| `qsSizesInTileRequestDialog` | `qs_sizes_in_tile_request_dialog` | true | 2 | 默认开 |
| `qsSplitInternetTileRw` | `qs_split_internet_tile_rw` | true | 1 | 默认开 |
| `qsSplitInternetTileSuppression` | `qs_split_internet_tile_suppression` | false | 1 | 仅1处引用 |
| `qsTileDetailedView` | `qs_tile_detailed_view` | false | 2 |  |
| `qsTilesAccessibilityImprovements` | `qs_tiles_accessibility_improvements` | false | 1 | 仅1处引用 |
| `qsTilesRevealAnimation` | `qs_tiles_reveal_animation` | false | 1 | 仅1处引用 |
| `qsTilesRevealAnimationSingleShade` | `qs_tiles_reveal_animation_single_shade` | false | 1 | 仅1处引用 |
| `qsToolbarTweaks` | `qs_toolbar_tweaks` | false | 2 |  |
| `qsWifiCommercialNetworking` | `qs_wifi_commercial_networking` | false | 4 |  |
| `qsWifiConfig` | `qs_wifi_config` | false | 1 | 仅1处引用 |
| `qsWifiMultiuser` | `qs_wifi_multiuser` | false | 1 | 仅1处引用 |
| `removeNearbyShareTileAnimation` | `remove_nearby_share_tile_animation` | false | 0 | 零引用 |
| `scrollShadeOnBottomNotifExpand` | `scroll_shade_on_bottom_notif_expand` | true | 1 | 默认开 |
| `shadeDisplaysMirrorDisplayMultiUser` | `shade_displays_mirror_display_multi_user` | false | 1 | 仅1处引用 |
| `shadeHeaderClockInLayout` | `shade_header_clock_in_layout` | true | 1 | 默认开 |
| `shadeQsvisibleLogic` | `shade_qsvisible_logic` | false | 1 | 仅1处引用 |
| `showIconInEmptyShade` | `show_icon_in_empty_shade` | true | 1 | 默认开 |
| `spatialModelPushbackInShader` | `spatial_model_pushback_in_shader` | true | 0 | 默认开 |
| `unifiedShadeDimensions` | `unified_shade_dimensions` | false | 12 |  |

### 2. Keyguard / Bouncer / Flexiglass / 解锁生物识别（65 个：默认开 23 / 默认关 42）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `addNewUnlockHintOnKeyguard` | `add_new_unlock_hint_on_keyguard` | false | 1 | 仅1处引用 |
| `addNewUnlockHintOnKeyguard2` | `add_new_unlock_hint_on_keyguard_2` | false | 1 | 仅1处引用 |
| `allowUserActivityOnKeyguard` | `allow_user_activity_on_keyguard` | false | 1 | 仅1处引用 |
| `alternateBouncerHandlerThread` | `alternate_bouncer_handler_thread` | true | 6 | 默认开 |
| `backButtonOnBouncerFix` | `back_button_on_bouncer_fix` | false | 1 | 仅1处引用 |
| `backButtonOnBouncerFix2` | `back_button_on_bouncer_fix_2` | false | 1 | 仅1处引用 |
| `blackScreenOnSceneContainerStartFix` | `black_screen_on_scene_container_start_fix` | true | 3 | 默认开 |
| `blockAutomaticKeyguardAutofocus` | `block_automatic_keyguard_autofocus` | true | 1 | 默认开 |
| `bouncerAccessibilityButtonForDesktop` | `bouncer_accessibility_button_for_desktop` | false | 1 | 桌面专用 |
| `bouncerImeTransitionSync` | `bouncer_ime_transition_sync` | false | 1 | 仅1处引用 |
| `bouncerTransitionStateToSnapshotflow` | `bouncer_transition_state_to_snapshotflow` | false | 6 | ★补丁开 |
| `bouncerUiRevamp` | `bouncer_ui_revamp` | true | 19 | 默认开 |
| `bouncerUiRevamp2` | `bouncer_ui_revamp_2` | true | 14 | 默认开 |
| `communalBouncerDoNotModifyPluginOpen` | `communal_bouncer_do_not_modify_plugin_open` | true | 1 | 默认开 |
| `composeBouncer` | `compose_bouncer` | false | 1 | ★补丁开 |
| `composeFocusRingsOnLockScreen` | `compose_focus_rings_on_lock_screen` | false | 3 |  |
| `containerizeBouncerOnLargeScreens` | `containerize_bouncer_on_large_screens` | false | 1 | 仅1处引用 |
| `containerizeBouncerOnLargeScreens2` | `containerize_bouncer_on_large_screens_2` | false | 1 | 仅1处引用 |
| `deprecateAlternateBouncerKeyguardState` | `deprecate_alternate_bouncer_keyguard_state` | false | 1 | ★补丁开 |
| `disableDoubleClickSwapOnBouncer` | `disable_double_click_swap_on_bouncer` | false | 2 |  |
| `disableDoubleClickSwapOnBouncer2` | `disable_double_click_swap_on_bouncer_2` | false | 2 |  |
| `disableUserSwitcherDropdownOnBouncer` | `disable_user_switcher_dropdown_on_bouncer` | false | 1 | 仅1处引用 |
| `disableUserSwitcherDropdownOnBouncer2` | `disable_user_switcher_dropdown_on_bouncer_2` | false | 1 | 仅1处引用 |
| `enableLockscreenBlur` | `enable_lockscreen_blur` | false | 1 | 仅1处引用 |
| `enabledNotesLockscreenConsentFlow` | `enabled_notes_lockscreen_consent_flow` | true | 3 | 默认开 |
| `endGoingAwayTransitionOnLockscreenShown` | `end_going_away_transition_on_lockscreen_shown` | true | 1 | 默认开 |
| `faceUnlockDefaultRippleLocationFix` | `face_unlock_default_ripple_location_fix` | false | 1 | 仅1处引用 |
| `faceUnlockRetryButtonOnBouncer` | `face_unlock_retry_button_on_bouncer` | false | 1 | 仅1处引用 |
| `flexiglassAospSliceView` | `flexiglass_aosp_slice_view` | true | 1 | 默认开 |
| `flexiglassReportExpensiveFrames` | `flexiglass_report_expensive_frames` | true | 1 | 默认开 |
| `focusAnythingOnBouncer2` | `focus_anything_on_bouncer_2` | true | 10 | 默认开 |
| `gateUnlockedScreenOffOnControl` | `gate_unlocked_screen_off_on_control` | false | 1 | 已对齐 ROM=false（原 Soong=true） |
| `glanceableHubAllowKeyguardWhenDreaming` | `glanceable_hub_allow_keyguard_when_dreaming` | false | 3 |  |
| `hideNavigationBarsOnLockscreenIfBouncerHasBackButton` | `hide_navigation_bars_on_lockscreen_if_bouncer_has_back_button` | false | 1 | 仅1处引用 |
| `keyguardRemoveImeFocus` | `keyguard_remove_ime_focus` | false | 1 | 仅1处引用 |
| `keyguardStateCallbackStartableRefactor` | `keyguard_state_callback_startable_refactor` | false | 4 | ★补丁开 |
| `keyguardSurfaceBehindAnimationEnabledConfig` | `keyguard_surface_behind_animation_enabled_config` | false | 1 | 仅1处引用 |
| `keyguardTransitionForceFinishOnScreenOff` | `keyguard_transition_force_finish_on_screen_off` | false | 1 | 调试/高危 |
| `lockscreenBlurForNotifications` | `lockscreen_blur_for_notifications` | false | 1 | 仅1处引用 |
| `lockscreenBlurThrottling` | `lockscreen_blur_throttling` | true | 1 | 默认开 |
| `lockscreenBundleHeaderBlur` | `lockscreen_bundle_header_blur` | true | 1 | 默认开 |
| `lockscreenGoneVisibilityRaceFix` | `lockscreen_gone_visibility_race_fix` | true | 1 | 默认开 |
| `mediaProjectionDialogBehindLockscreen` | `media_projection_dialog_behind_lockscreen` | true | 1 | 默认开 |
| `moreIndicatorsAndButtonsOnPasswordBouncer` | `more_indicators_and_buttons_on_password_bouncer` | false | 1 | 仅1处引用 |
| `moreIndicatorsAndButtonsOnPasswordBouncer2` | `more_indicators_and_buttons_on_password_bouncer_2` | false | 1 | 仅1处引用 |
| `moveKeyguardGoingAway` | `move_keyguard_going_away` | false | 3 |  |
| `nonTouchscreenDevicesBypassFalsing` | `non_touchscreen_devices_bypass_falsing` | false | 4 |  |
| `playKeyguardSoundsInFlexiglass` | `play_keyguard_sounds_in_flexiglass` | false | 5 | ★补丁开 |
| `pressAnyKeyToAccessBouncer` | `press_any_key_to_access_bouncer` | false | 1 | 仅1处引用 |
| `pressAnyKeyToAccessBouncer2` | `press_any_key_to_access_bouncer_2` | false | 2 |  |
| `restToUnlock` | `rest_to_unlock` | false | 2 |  |
| `revampedBouncerMessages` | `revamped_bouncer_messages` | true | 3 | 默认开 |
| `runFingerprintDetectOnDismissibleKeyguard` | `run_fingerprint_detect_on_dismissible_keyguard` | false | 0 | 零引用 |
| `sceneBoundsUpdateOnConfigChange` | `scene_bounds_update_on_config_change` | true | 1 | 默认开 |
| `sceneContainer` | `scene_container` | true | 7 | 默认开 |
| `sceneFilterMultipleTouchStreams` | `scene_filter_multiple_touch_streams` | true | 1 | 默认开 |
| `showLanguageCodeOnBouncer` | `show_language_code_on_bouncer` | false | 1 | 仅1处引用 |
| `signOutButtonOnKeyguardStatusBar` | `sign_out_button_on_keyguard_status_bar` | false | 1 | 仅1处引用 |
| `signOutButtonOnKeyguardStatusBar2` | `sign_out_button_on_keyguard_status_bar_2` | false | 1 | 仅1处引用 |
| `standaloneFingerprintLockScreenUxFix` | `standalone_fingerprint_lock_screen_ux_fix` | false | 3 |  |
| `startOnGoneSceneIfNoLockscreen` | `start_on_gone_scene_if_no_lockscreen` | false | 2 |  |
| `supervisionLockscreenScene` | `supervision_lockscreen_scene` | false | 7 |  |
| `syncNoteLockscreenShortcutWithAppSelection` | `sync_note_lockscreen_shortcut_with_app_selection` | true | 1 | 默认开 |
| `transitionToBouncerWhileSwitchingUsers` | `transition_to_bouncer_while_switching_users` | true | 1 | 默认开 |
| `udfpsDedicatedWindowThread` | `udfps_dedicated_window_thread` | true | 3 | 默认开 |

### 3. 状态栏 / 图标 / 状态芯片 / 手势导航（41 个：默认开 15 / 默认关 26）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `aodMonochromeIconRefactor` | `aod_monochrome_icon_refactor` | true | 1 | 默认开 |
| `aodNotifIconOutline` | `aod_notif_icon_outline` | true | 0 | 默认开 |
| `batteryChangeReportDeduplication` | `battery_change_report_deduplication` | true | 1 | 默认开 |
| `contextMenuActionChipBrandingUpdate` | `context_menu_action_chip_branding_update` | false | 0 | 零引用 |
| `desktopAvControlsIcons` | `desktop_av_controls_icons` | true | 2 | 默认开/桌面专用 |
| `desktopStatusBarTapsCloseAllApps` | `desktop_status_bar_taps_close_all_apps` | false | 1 | 桌面专用 |
| `disableStatusBarFocusRestoration` | `disable_status_bar_focus_restoration` | false | 1 | 仅1处引用 |
| `edgeBackGestureHandlerThread` | `edge_back_gesture_handler_thread` | false | 1 | 仅1处引用 |
| `enableCueBarAnimatedIcon` | `enable_cue_bar_animated_icon` | false | 1 | 仅1处引用 |
| `floatingMenuHearingDeviceStatusIcon` | `floating_menu_hearing_device_status_icon` | false | 0 | 零引用 |
| `gestureNavigationSurfaceOptimization` | `gesture_navigation_surface_optimization` | false | 0 | 零引用 |
| `groupedPrivacyChip` | `grouped_privacy_chip` | true | 4 | 默认开 |
| `nesteddraggableGesturePickup` | `nesteddraggable_gesture_pickup` | true | 0 | 默认开 |
| `ongoingActivityChipsOnDream` | `ongoing_activity_chips_on_dream` | false | 1 | 仅1处引用 |
| `opaqueStatusBar` | `opaque_status_bar` | false | 2 |  |
| `preloadDedupeNotificationIcons` | `preload_dedupe_notification_icons` | true | 1 | 默认开 |
| `privacyDotLiveRegion` | `privacy_dot_live_region` | false | 2 |  |
| `statusBarAlwaysUseRegionSampling` | `status_bar_always_use_region_sampling` | false | 1 | 仅1处引用 |
| `statusBarAssistantIcon` | `status_bar_assistant_icon` | false | 1 | 仅1处引用 |
| `statusBarChipToHunAnimation` | `status_bar_chip_to_hun_animation` | false | 1 | 仅1处引用 |
| `statusBarChipsReturnAnimations` | `status_bar_chips_return_animations` | false | 1 | 仅1处引用 |
| `statusBarEventForwardingModernization` | `status_bar_event_forwarding_modernization` | true | 1 | 默认开 |
| `statusBarForDesktop` | `status_bar_for_desktop` | false | 2 | 桌面专用 |
| `statusBarImeChip` | `status_bar_ime_chip` | false | 1 | 仅1处引用 |
| `statusBarIsBatteryChipControlledByConfig` | `status_bar_is_battery_chip_controlled_by_config` | false | 1 | 仅1处引用 |
| `statusBarIsConnectedDisplayChipControlledByConfig` | `status_bar_is_connected_display_chip_controlled_by_config` | true | 1 | 默认开 |
| `statusBarLongPressGestureDetectorPerDisplay` | `status_bar_long_press_gesture_detector_per_display` | false | 2 |  |
| `statusBarMobileIconKairos` | `status_bar_mobile_icon_kairos` | false | 1 | 仅1处引用 |
| `statusBarMoveDateTimeToFarRight` | `status_bar_move_date_time_to_far_right` | false | 1 | 仅1处引用 |
| `statusBarNotificationIconsInCompose` | `status_bar_notification_icons_in_compose` | false | 1 | 仅1处引用 |
| `statusBarPopupChips` | `status_bar_popup_chips` | false | 2 |  |
| `statusBarRootModernization` | `status_bar_root_modernization` | true | 0 | 默认开 |
| `statusBarScreenDecorTouchHandlingFix` | `status_bar_screen_decor_touch_handling_fix` | true | 3 | 默认开 |
| `statusBarShowIconsInSecureCamera` | `status_bar_show_icons_in_secure_camera` | true | 1 | 默认开 |
| `statusBarSystemStatusIconsInCompose` | `status_bar_system_status_icons_in_compose` | true | 1 | 默认开 |
| `statusBarUiThread` | `status_bar_ui_thread` | false | 0 | 零引用 |
| `statusIconsInComposeRefresh` | `status_icons_in_compose_refresh` | true | 1 | 默认开 |
| `stlUserActionGesture` | `stl_user_action_gesture` | false | 0 | 零引用 |
| `touchpadGestureTutorialBugFixes` | `touchpad_gesture_tutorial_bug_fixes` | true | 9 | 默认开 |
| `touchpadGestureTutorialUpdates` | `touchpad_gesture_tutorial_updates` | false | 0 | 零引用 |
| `updatedMediaChip` | `updated_media_chip` | false | 2 |  |

### 4. 通知内容 / HUN / 媒体控制与输出（43 个：默认开 15 / 默认关 28）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `asyncNotificationLaunchIpc` | `async_notification_launch_ipc` | true | 1 | 默认开 |
| `avalancheReplaceHunWhenCritical` | `avalanche_replace_hun_when_critical` | true | 0 | 默认开 |
| `defaultHunExpansion` | `default_hun_expansion` | true | 1 | 默认开 |
| `desktopOptimizedNotification` | `desktop_optimized_notification` | false | 0 | 零引用/桌面专用 |
| `doNotUseImmediateCoroutineDispatcher` | `do_not_use_immediate_coroutine_dispatcher` | false | 1 | 调试/高危 |
| `enableDesktopHeadsUpAppearanceController` | `enable_desktop_heads_up_appearance_controller` | false | 1 | 桌面专用 |
| `extendedHunTimerWithMouse` | `extended_hun_timer_with_mouse` | false | 0 | 零引用 |
| `headsUpNotificationAccessibilityHide` | `heads_up_notification_accessibility_hide` | false | 1 | 仅1处引用 |
| `hearingDeviceControlNotification` | `hearing_device_control_notification` | true | 1 | 默认开 |
| `hunTimerPauseOnHover` | `hun_timer_pause_on_hover` | true | 1 | 默认开 |
| `inlineNotificationSettingsAccess` | `inline_notification_settings_access` | true | 2 | 默认开 |
| `mediaComposeCompressedDefaultTransition` | `media_compose_compressed_default_transition` | true | 2 | 默认开 |
| `mediaComposeSurfaceEffects` | `media_compose_surface_effects` | true | 1 | 默认开 |
| `mediaComposeTurbulenceNoise` | `media_compose_turbulence_noise` | false | 0 | 零引用 |
| `mediaControlsButtonMedia3` | `media_controls_button_media3` | false | 1 | 仅1处引用 |
| `mediaControlsButtonMedia3Placement` | `media_controls_button_media3_placement` | false | 0 | 零引用 |
| `mediaControlsInCompose` | `media_controls_in_compose` | false | 1 | 仅1处引用 |
| `mediaOutputDialogUseDisplayContext` | `media_output_dialog_use_display_context` | false | 6 |  |
| `mediaOutputDialogVolumeLockupFix` | `media_output_dialog_volume_lockup_fix` | false | 1 | 仅1处引用 |
| `notifBriefs` | `notif_briefs` | false | 1 | 仅1处引用 |
| `notificationAccessibleDismissButton` | `notification_accessible_dismiss_button` | true | 1 | 默认开 |
| `notificationAddXOnHoverToDismiss` | `notification_add_x_on_hover_to_dismiss` | false | 2 | ★通知补丁开 |
| `notificationAmbientSuppressionAfterInflation` | `notification_ambient_suppression_after_inflation` | false | 1 | 仅1处引用 |
| `notificationAnimatedActionStyle2026` | `notification_animated_action_style_2026` | true | 0 | 默认开 |
| `notificationAvalancheSuppression` | `notification_avalanche_suppression` | true | 0 | 默认开 |
| `notificationBackgroundTintOptimization` | `notification_background_tint_optimization` | false | 1 | 已对齐 ROM=false（修复通知卡片透明） |
| `notificationChildrenContainerMinHeight` | `notification_children_container_min_height` | true | 1 | 默认开 |
| `notificationColorUpdateLogger` | `notification_color_update_logger` | false | 2 | 调试/高危 |
| `notificationDebugDrawing` | `notification_debug_drawing` | false | 2 | 调试/高危 |
| `notificationDeveloperLogging` | `notification_developer_logging` | false | 6 | 调试/高危 |
| `notificationFooterBackgroundTintOptimization` | `notification_footer_background_tint_optimization` | false | 1 | 仅1处引用 |
| `notificationMarkHunSeen` | `notification_mark_hun_seen` | false | 1 | 仅1处引用 ★通知补丁开 |
| `notificationRowHardwareUriDecoding` | `notification_row_hardware_uri_decoding` | false | 1 | 仅1处引用 |
| `notificationSectionClearButtonHoverFix` | `notification_section_clear_button_hover_fix` | false | 1 | 仅1处引用 |
| `notificationShowBadRemovalForNonPrimary` | `notification_show_bad_removal_for_non_primary` | false | 1 | 仅1处引用 |
| `notificationStorageAlertsChannel` | `notification_storage_alerts_channel` | false | 1 | 仅1处引用 |
| `notificationSummarizationAllowAnimation` | `notification_summarization_allow_animation` | true | 1 | 默认开 |
| `notificationSwipeBlockMouseTrackpad` | `notification_swipe_block_mouse_trackpad` | true | 1 | 默认开 |
| `notificationXButtonClipFix` | `notification_x_button_clip_fix` | false | 1 | 仅1处引用 ★通知补丁开 |
| `notificationsHideOnDisplaySwitch` | `notifications_hide_on_display_switch` | false | 1 | 仅1处引用 |
| `richAodMedia` | `rich_aod_media` | false | 0 | 零引用 |
| `syncHunHeight` | `sync_hun_height` | false | 1 | 仅1处引用 |
| `umoHeadsUp` | `umo_heads_up` | false | 0 | 零引用 |

### 5. 梦境 Dream / AOD / 充电 / 电源 / 唤醒（18 个：默认开 8 / 默认关 10）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `ambientCuePlugin` | `ambient_cue_plugin` | true | 1 | 默认开 |
| `brightnessDialogNotFocusable` | `brightness_dialog_not_focusable` | false | 1 | 仅1处引用 |
| `brightnessSliderFocusState` | `brightness_slider_focus_state` | false | 0 | 零引用 |
| `chargingRippleDedicatedWindowThread` | `charging_ripple_dedicated_window_thread` | false | 1 | 仅1处引用 |
| `disableDreamSuppressionV2` | `disable_dream_suppression_v2` | true | 1 | 默认开 |
| `doubleTapToSleep` | `double_tap_to_sleep` | false | 3 |  |
| `dreamOcclusionRefactor` | `dream_occlusion_refactor` | true | 1 | 默认开 |
| `dreamOverlayUdf` | `dream_overlay_udf` | false | 1 | 仅1处引用 |
| `dreamOverlayUpdatedUi` | `dream_overlay_updated_ui` | true | 0 | 默认开 |
| `enableAmbientCueWithImeVisible` | `enable_ambient_cue_with_ime_visible` | true | 1 | 默认开 |
| `lowLightClockDream` | `low_light_clock_dream` | false | 0 | 零引用 |
| `lowLightSensorWhileScreenOn` | `low_light_sensor_while_screen_on` | false | 1 | 仅1处引用 |
| `powerMenuAnimateBlurRadius` | `power_menu_animate_blur_radius` | false | 0 | 零引用 |
| `restartDreamOnUnocclude` | `restart_dream_on_unocclude` | false | 2 |  |
| `themeOverlayControllerWakefulnessDeprecation` | `theme_overlay_controller_wakefulness_deprecation` | false | 1 | 仅1处引用 |
| `uprightChargingDreamsSetup` | `upright_charging_dreams_setup` | true | 1 | 默认开 |
| `wakefulnessEventsSharedFlow` | `wakefulness_events_shared_flow` | true | 2 | 默认开 |
| `wakefulnessForAnimations` | `wakefulness_for_animations` | true | 4 | 默认开 |

### 6. 壁纸 / 时钟 / 模糊 / 主题与动画效果（17 个：默认开 10 / 默认关 7）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `animationLibraryDynamicTargetResolution` | `animation_library_dynamic_target_resolution` | true | 1 | 默认开 |
| `animationLibraryOverrideDialogBackgroundOpacity` | `animation_library_override_dialog_background_opacity` | true | 1 | 默认开 |
| `animationLibrarySharedContainer` | `animation_library_shared_container` | true | 1 | 默认开 |
| `animationLibraryShellMigration` | `animation_library_shell_migration` | false | 1 | 仅1处引用 |
| `animationLibrarySpringWobble` | `animation_library_spring_wobble` | true | 1 | 默认开 |
| `animationLibraryStableSpringPivot` | `animation_library_stable_spring_pivot` | false | 1 | 仅1处引用 |
| `blurOnMoreSurfaces` | `blur_on_more_surfaces` | true | 1 | 默认开 |
| `clockModernization` | `clock_modernization` | true | 2 | 默认开 |
| `clockStackUpdate` | `clock_stack_update` | false | 1 | 仅1处引用 |
| `enableInsetFocusRings` | `enable_inset_focus_rings` | true | 2 | 默认开 |
| `enableMaterialFocusRings` | `enable_material_focus_rings` | false | 0 | 零引用 |
| `fixExpandableColorRecomposition` | `fix_expandable_color_recomposition` | true | 0 | 默认开 |
| `hardwareColorStyles` | `hardware_color_styles` | true | 1 | 默认开 |
| `headlineContentColor` | `headline_content_color` | false | 1 | 仅1处引用 |
| `screenshotDismissalSpring` | `screenshot_dismissal_spring` | false | 2 |  |
| `stlFlingDynamicSpring` | `stl_fling_dynamic_spring` | true | 0 | 默认开 |
| `wallpaperZoomEnabledConfig` | `wallpaper_zoom_enabled_config` | false | 1 | 仅1处引用 |

### 7. 无障碍 / 音量声音 / 触感输入（17 个：默认开 12 / 默认关 5）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `accessibilityKeyLaunchSuwAssistiveOptionsInOobe` | `accessibility_key_launch_suw_assistive_options_in_oobe` | true | 1 | 默认开 |
| `captionsToggleInVolumeDialogV1` | `captions_toggle_in_volume_dialog_v1` | true | 2 | 默认开 |
| `enableContextualTipForMuteVolume` | `enable_contextual_tip_for_mute_volume` | true | 0 | 默认开 |
| `fetchBookmarksXmlKeyboardShortcuts` | `fetch_bookmarks_xml_keyboard_shortcuts` | true | 0 | 默认开 |
| `floatingMenuMagnificationStatusFix` | `floating_menu_magnification_status_fix` | true | 2 | 默认开 |
| `floatingMenuMagnificationStatusLeakFix` | `floating_menu_magnification_status_leak_fix` | true | 4 | 默认开 |
| `hideRingerButtonInSingleVolumeMode` | `hide_ringer_button_in_single_volume_mode` | false | 0 | 零引用 |
| `keyboardDockingIndicator` | `keyboard_docking_indicator` | false | 1 | 仅1处引用 |
| `keyboardTouchpadContextualEducation` | `keyboard_touchpad_contextual_education` | true | 1 | 默认开 |
| `magnificationFullscreenBorderFixCorners` | `magnification_fullscreen_border_fix_corners` | true | 1 | 默认开 |
| `nesteddraggableTouchpadPanDrags` | `nesteddraggable_touchpad_pan_drags` | false | 1 | 仅1处引用 |
| `newVolumePanel` | `new_volume_panel` | true | 1 | 默认开 |
| `redesignMagnificationWindowSize` | `redesign_magnification_window_size` | false | 1 | 仅1处引用 |
| `screenshotRemoveNonforcedSound` | `screenshot_remove_nonforced_sound` | true | 1 | 默认开 |
| `stlNoTransitionReadDuringElementComposition` | `stl_no_transition_read_during_element_composition` | true | 0 | 默认开 |
| `suppressReorderingAllowedDuringInteraction` | `suppress_reordering_allowed_during_interaction` | true | 1 | 默认开 |
| `volumeDialogHorizontalNoButtons` | `volume_dialog_horizontal_no_buttons` | false | 1 | 仅1处引用 |

### 8. 桌面模式 / 大屏 / 折叠 / 多屏窗口（17 个：默认开 3 / 默认关 14）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `checkDesktopModeForSpacialModelAppPushback` | `check_desktop_mode_for_spacial_model_app_pushback` | false | 2 | 桌面专用 |
| `desktopAvControlsBeamforming` | `desktop_av_controls_beamforming` | false | 3 | 桌面专用 |
| `desktopAvControlsPopup` | `desktop_av_controls_popup` | true | 1 | 默认开/桌面专用 |
| `desktopAvControlsStudioMicDrillIn` | `desktop_av_controls_studio_mic_drill_in` | false | 9 | 桌面专用 |
| `desktopSizing` | `desktop_sizing` | false | 1 | 桌面专用 |
| `enableDesktopCalendarOverlay` | `enable_desktop_calendar_overlay` | false | 1 | 桌面专用 |
| `enableDesktopGrowth` | `enable_desktop_growth` | true | 1 | 默认开/桌面专用 |
| `enableHsumLoginScreenInSysui` | `enable_hsum_login_screen_in_sysui` | false | 2 | 桌面专用 |
| `enableNoteHsumDevOptionFix` | `enable_note_hsum_dev_option_fix` | true | 0 | 默认开/桌面专用 |
| `expandedPrivacyIndicatorsOnLargeScreen` | `expanded_privacy_indicators_on_large_screen` | false | 2 |  |
| `fixMultiDisplayAutoHide` | `fix_multi_display_auto_hide` | false | 1 | 仅1处引用 |
| `largeScreenRecordMarkup` | `large_screen_record_markup` | false | 0 | 零引用 |
| `largeScreenRegionRecording` | `large_screen_region_recording` | false | 1 | 仅1处引用 |
| `largeScreenScreencaptureFrontCamera` | `large_screen_screencapture_front_camera` | false | 1 | 仅1处引用 |
| `largeScreenScreencaptureShowClicksAndKeys` | `large_screen_screencapture_show_clicks_and_keys` | false | 1 | 仅1处引用 |
| `largeScreenScreenshotAutoCopy` | `large_screen_screenshot_auto_copy` | false | 1 | 仅1处引用 |
| `largeScreenScreenshotSaveLocation` | `large_screen_screenshot_save_location` | false | 2 |  |

### 9. 截图 / 录屏投屏 / 系统其他与开发调试（94 个：默认开 51 / 默认关 43）

| 方法名 | aconfig 短名 | 默认 | 引用文件数 | 标注 |
|---|---|---|---|---|
| `broadcastDispatcherCustomExecutor` | `broadcast_dispatcher_custom_executor` | false | 1 | 仅1处引用 |
| `centralizedImageLoader` | `centralized_image_loader` | false | 1 | 仅1处引用 |
| `classicFlagsMultiUser` | `classic_flags_multi_user` | true | 1 | 默认开 |
| `clipboardOverlayMultiuser` | `clipboard_overlay_multiuser` | true | 6 | 默认开 |
| `communalFloatingEditMenu` | `communal_floating_edit_menu` | true | 1 | 默认开 |
| `communalHub` | `communal_hub` | true | 5 | 默认开 |
| `communalStandaloneSupport` | `communal_standalone_support` | false | 0 | 零引用 |
| `communalWidgetPopulationOptimization` | `communal_widget_population_optimization` | false | 3 |  |
| `controlsUnbindAfterInactivity` | `controls_unbind_after_inactivity` | true | 4 | 默认开 |
| `controlsValidatePreferredPackages` | `controls_validate_preferred_packages` | true | 4 | 默认开 |
| `decoupleViewControllerInAnimlib` | `decouple_view_controller_in_animlib` | false | 0 | 零引用 |
| `deleteOrphanedScreenshotsOnOverwrite` | `delete_orphaned_screenshots_on_overwrite` | false | 1 | 仅1处引用 |
| `depthControllerCleanup` | `depth_controller_cleanup` | true | 1 | 默认开 |
| `disableContextualTipsFrequencyCheck` | `disable_contextual_tips_frequency_check` | false | 0 | 零引用 |
| `disableContextualTipsIosSwitcherCheck` | `disable_contextual_tips_ios_switcher_check` | false | 0 | 零引用 |
| `dismissActionDoesNotRunCancelAction` | `dismiss_action_does_not_run_cancel_action` | true | 1 | 默认开 |
| `doNotUseRunBlocking` | `do_not_use_run_blocking` | false | 10 | 调试/高危 |
| `dynamicHotspotGreyout` | `dynamic_hotspot_greyout` | false | 0 | 零引用 |
| `enableAceAutofillRemoteAppRenderer` | `enable_ace_autofill_remote_app_renderer` | true | 1 | 默认开 |
| `enableComposeExternalDisplayDialog` | `enable_compose_external_display_dialog` | true | 2 | 默认开 |
| `enableDraftMessageAppFunction` | `enable_draft_message_app_function` | false | 0 | 零引用 |
| `enableLayoutTracing` | `enable_layout_tracing` | false | 1 | 调试/高危 |
| `enableMinmode` | `enable_minmode` | true | 3 | 默认开 |
| `enableNoteInActionCorner` | `enable_note_in_action_corner` | true | 1 | 默认开 |
| `enableScreenshotListener` | `enable_screenshot_listener` | true | 1 | 默认开 |
| `enableShortContentOverscrollUnconditionally` | `enable_short_content_overscroll_unconditionally` | true | 2 | 默认开 |
| `enableSuggestedDeviceUi` | `enable_suggested_device_ui` | true | 5 | 默认开 |
| `enableUnderlay` | `enable_underlay` | true | 1 | 默认开 |
| `enableViewCaptureTracing` | `enable_view_capture_tracing` | true | 1 | 默认开 |
| `enforceValueAnimatorTraceName` | `enforce_value_animator_trace_name` | false | 1 | 调试/高危 |
| `exampleFlag` | `example_flag` | false | 1 | 调试/高危 |
| `expandCollapsePrivacyDialog` | `expand_collapse_privacy_dialog` | true | 1 | 默认开 |
| `expandableForceModifierImplementation` | `expandable_force_modifier_implementation` | false | 0 | 零引用 |
| `expandedAudioDetailedView` | `expanded_audio_detailed_view` | false | 1 | 仅1处引用 |
| `extendedAppsShortcutCategory` | `extended_apps_shortcut_category` | true | 2 | 默认开 |
| `fixCollapsingOvershootTiming` | `fix_collapsing_overshoot_timing` | true | 1 | 默认开 |
| `fixPredictiveBackClipping` | `fix_predictive_back_clipping` | true | 0 | 默认开 |
| `flashlightStrength` | `flashlight_strength` | true | 1 | 默认开 |
| `floatingMenuAdjustCutoutAvoidance` | `floating_menu_adjust_cutout_avoidance` | true | 1 | 默认开 |
| `floatingMenuDragToHide` | `floating_menu_drag_to_hide` | false | 1 | 仅1处引用 |
| `floatingMenuLayoutUpdate` | `floating_menu_layout_update` | true | 1 | 默认开 |
| `floatingMenuMoreOptions` | `floating_menu_more_options` | true | 1 | 默认开 |
| `floatingMenuOnHeadlessUser` | `floating_menu_on_headless_user` | true | 1 | 默认开 |
| `fpWatchdogMove` | `fp_watchdog_move` | true | 3 | 默认开 |
| `fullscreenGlobalActionsLite` | `fullscreen_global_actions_lite` | true | 0 | 默认开 |
| `glanceableHubDirectEditMode` | `glanceable_hub_direct_edit_mode` | true | 1 | 默认开 |
| `glanceableHubV2` | `glanceable_hub_v2` | true | 9 | 默认开 |
| `globalActionsFeedbackAction` | `global_actions_feedback_action` | true | 1 | 默认开 |
| `globalActionsFeedbackActivityScreenshot` | `global_actions_feedback_activity_screenshot` | false | 3 |  |
| `handleBootCompletedOnSeparateThread` | `handle_boot_completed_on_separate_thread` | true | 1 | 默认开 |
| `headlineUmo` | `headline_umo` | false | 0 | 零引用 |
| `hideSignOutButtonWhenUserSetupIsNotComplete` | `hide_sign_out_button_when_user_setup_is_not_complete` | false | 1 | 仅1处引用 |
| `internetDialogDelegateLegacyDeprecation` | `internet_dialog_delegate_legacy_deprecation` | true | 2 | 默认开 |
| `launchDefaultNotesAppInActivity` | `launch_default_notes_app_in_activity` | false | 2 |  |
| `launchNewFsiOnUpdate` | `launch_new_fsi_on_update` | true | 1 | 默认开 |
| `lazyLoadPinShapeAnimations` | `lazy_load_pin_shape_animations` | false | 2 |  |
| `modesUiDialogPaging` | `modes_ui_dialog_paging` | false | 1 | 仅1处引用 |
| `msdlFeedback` | `msdl_feedback` | true | 11 | 默认开 |
| `newScreenRecordToolbar` | `new_screen_record_toolbar` | true | 1 | 默认开 |
| `newScreenRecordToolbarMarkup` | `new_screen_record_toolbar_markup` | false | 1 | 仅1处引用 |
| `overrideSuppressOverlayCondition` | `override_suppress_overlay_condition` | false | 1 | 仅1处引用 |
| `permissionHelperInlineUiRichOngoing` | `permission_helper_inline_ui_rich_ongoing` | false | 2 |  |
| `pinInputFieldStyledFocusState` | `pin_input_field_styled_focus_state` | true | 4 | 默认开 |
| `preventClippingSmartActionButtons` | `prevent_clipping_smart_action_buttons` | false | 2 |  |
| `privacyIndicatorOobeHide` | `privacy_indicator_oobe_hide` | true | 1 | 默认开 |
| `pssTaskSwitcher` | `pss_task_switcher` | false | 1 | 仅1处引用 |
| `qrCodeScannerIntentAction` | `qr_code_scanner_intent_action` | true | 1 | 默认开 |
| `screenReactions` | `screen_reactions` | false | 1 | 仅1处引用 |
| `screenReactionsExtensionGreenScreen` | `screen_reactions_extension_green_screen` | false | 0 | 零引用 |
| `screenReactionsNewEdu` | `screen_reactions_new_edu` | true | 1 | 默认开 |
| `screenRecordingMicTrack` | `screen_recording_mic_track` | false | 1 | 仅1处引用 |
| `screenshotExcludeLayers` | `screenshot_exclude_layers` | true | 3 | 默认开 |
| `screenshotMultidisplayFocusChange` | `screenshot_multidisplay_focus_change` | true | 0 | 默认开 |
| `screenshotScrollCaptureTimeout` | `screenshot_scroll_capture_timeout` | true | 1 | 默认开 |
| `scrollToTopFeature` | `scroll_to_top_feature` | false | 2 |  |
| `secondaryUserWidgetHost` | `secondary_user_widget_host` | false | 1 | 仅1处引用 |
| `shareScreenPrivacyIndicator` | `share_screen_privacy_indicator` | false | 2 |  |
| `shortcutHelperDialog` | `shortcut_helper_dialog` | false | 1 | 仅1处引用 |
| `shortcutHelperKeyGlyph` | `shortcut_helper_key_glyph` | true | 5 | 默认开 |
| `showClipboardIndication` | `show_clipboard_indication` | false | 2 |  |
| `smallScreenScreencaptureShare` | `small_screen_screencapture_share` | false | 2 |  |
| `smartspaceRelocateToBottom` | `smartspace_relocate_to_bottom` | false | 0 | 零引用 |
| `stlFlingAnimationConsumeOvershoot` | `stl_fling_animation_consume_overshoot` | true | 0 | 默认开 |
| `stlFlingDelegateUseTargetContent` | `stl_fling_delegate_use_target_content` | true | 0 | 默认开 |
| `stlRemoveCanceledTransitionFiltration` | `stl_remove_canceled_transition_filtration` | true | 1 | 默认开 |
| `strongAuthRequiredAfterSignOutMessageFix` | `strong_auth_required_after_sign_out_message_fix` | false | 1 | 仅1处引用 |
| `sysuiTeamfood` | `sysui_teamfood` | false | 1 | 调试/高危 |
| `uiDispatcherForSysuiLifecycle` | `ui_dispatcher_for_sysui_lifecycle` | false | 2 |  |
| `useAndroidUiDispatcher` | `use_android_ui_dispatcher` | true | 2 | 默认开 |
| `useMultisensoryManagerFeedback` | `use_multisensory_manager_feedback` | true | 4 | 默认开 |
| `useOnDeviceEnteredFlow` | `use_on_device_entered_flow` | false | 2 |  |
| `userPresentBroadcast` | `user_present_broadcast` | true | 3 | 默认开 |
| `visualStabilityUseStackExpansionFlow` | `visual_stability_use_stack_expansion_flow` | true | 1 | 默认开 |
| `wirelessConnectedDisplays` | `wireless_connected_displays` | false | 1 | 仅1处引用 |
