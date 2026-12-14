"""A01: independent module-boundary regression tests for Main's only gate."""
from pathlib import Path
import tempfile
import unittest

import verify


class ModuleBoundariesTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.gesture = self.root / "gesture"
        self.sources = []
        for name in ("api", "algorithm", "execution", "android"):
            path = self.gesture / name / "Example.kt"
            path.parent.mkdir(parents=True)
            path.write_text("package com.freedom.gesture.api\n", encoding="utf-8")
            self.sources.append(path)
        self.build = self.gesture / "build.gradle.kts"
        self.build.write_text("dependencies { }", encoding="utf-8")

    def test_ocr_management_uses_fixed_component_and_has_no_candidate_scan_api(self):
        host = (verify.ROOT / "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt").read_text(encoding="utf-8")
        manager = (verify.ROOT / "ocr/src/main/java/com/freedom/ocr/OcrManager.kt").read_text(encoding="utf-8")
        ui = (verify.ROOT / "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt").read_text(encoding="utf-8")
        manifest = (verify.ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn("ComponentName(FREEDOM_OCR_PACKAGE, FREEDOM_OCR_SERVICE)", host)
        self.assertIn("getServiceInfo(component", host)
        self.assertNotIn("queryIntentServices", host)
        self.assertNotIn("OcrPluginDiscoveryReport", host + manager + ui)
        self.assertNotIn("discoverInstalledPluginsWithDiagnostics", manager + ui)
        self.assertIn('<package android:name="com.freedom.ocr.plugin" />', manifest)
        self.assertIn("manager.connectionStatus()", ui)
        activity = (verify.ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        self.assertNotIn("pendingInstallApk", ui)
        self.assertIn("apk?.file?.delete()\n                    return@post", ui)
        self.assertIn("if (action.getOrNull() !is OcrPluginInstallAction.InstallerOpened) apk.file.delete()", ui)
        self.assertIn("if (action is OcrPluginInstallAction.InstallerOpened) pendingOcrInstallApk = file", activity)
        result = activity.split("override fun onActivityResult(", 1)[1]
        self.assertLess(result.index("pendingOcrInstallApk?.delete()"), result.index("uiHost?.onOcrSystemPackageResult("))
        self.assertIn('outState.putString("pending_ocr_install_apk", pendingOcrInstallApk?.absolutePath)', activity)
        lifecycle = (verify.ROOT / "ocr/src/main/java/com/freedom/ocr/OcrRuntimeFacts.kt").read_text(encoding="utf-8")
        self.assertNotIn("fun OcrPluginFailureKind.isRetryable()", lifecycle)
        self.assertNotIn("hostVersionCode", manager)
        self.assertFalse((verify.ROOT / "ocr-plugin-api/src/main/java/com/freedom/ocr/api/common/PluginCapabilityKeys.kt").exists())
        plugin = (verify.ROOT / "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt").read_text(encoding="utf-8")
        self.assertNotIn("AutoJs6 plugin API", plugin)
        self.assertNotIn("refreshServiceInfo", host)
        self.assertEqual(host.count("getServiceInfo("), 2)  # Android API variants in the single fixed query.
        self.assertNotIn("isNativeInferenceTimeoutSignal", manager)
        self.assertNotIn("isColdLoadTimeoutSignal", manager)
        self.assertNotIn("OcrColdLoadTimeout", plugin)
        sdk = verify.ROOT / "ocr-plugin/src/main/java/com/paddle/ocr"
        paddle = (sdk / "PaddleOCR.kt").read_text(encoding="utf-8")
        engine = (sdk / "engine/OCREngine.kt").read_text(encoding="utf-8")
        ort = (sdk / "engine/ORTSessionManager.kt").read_text(encoding="utf-8")
        model = (sdk / "model/ModelConfig.kt").read_text(encoding="utf-8")
        self.assertEqual(paddle.count("suspend fun create("), 1)
        self.assertNotIn("suspend fun recognize(", paddle)
        self.assertIn("recognizeWithDeadline(", paddle)
        self.assertNotIn("sdk-bitmap", engine)
        self.assertNotIn("sdk-bytes", engine)
        self.assertNotIn("context.assets", ort + model)
        self.assertIn("deadline: OcrInferenceDeadline,", ort)

    def test_ocr_image_selection_is_the_single_direct_recognition_entry(self):
        import shutil
        source = verify.ROOT / "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt"
        target = self.root / "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt"
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, target)
        verify.ocr_ui_boundary(self.root)
        original = target.read_text(encoding="utf-8")
        for invalid in (
            original.replace("startRecognition(bitmap, token)", "selectedBitmap = bitmap", 1),
            original.replace("manager.connectionStatus()", "manager.preflight()", 1),
            original.replace('filledAction(context, "选择图片并识别"', 'filledAction(context, "开始 OCR 识别"'),
            original.replace("        beginImageSelection()\n    }", "        updateTestControls()\n    }", 1),
            original.replace("}) decoded.getOrNull()?.let { (bitmap, preview) -> bitmap.recycle(); preview.recycle() }", "}) Unit", 1),
            original.replace("catch (failure: Throwable)", "catch (failure: Exception)", 1),
        ):
            target.write_text(invalid, encoding="utf-8")
            with self.subTest(source=invalid), self.assertRaises(AssertionError):
                verify.ocr_ui_boundary(self.root)

    def test_ocr_keeps_healthy_binding_and_retains_async_diagnostic_handler(self):
        manager = (verify.ROOT / "ocr/src/main/java/com/freedom/ocr/OcrManager.kt").read_text(encoding="utf-8")
        self.assertNotIn("scheduleIdleUnbind", manager)
        self.assertNotIn("IDLE_UNBIND_DELAY_MS", manager)
        self.assertNotIn("idleUnbindRunnable", manager)
        self.assertNotIn("OCR Binder 空闲释放", manager)
        self.assertIn("private val mainHandler = Handler(Looper.getMainLooper())", manager)
        self.assertIn("diagnosticChannel?.finishAsync(mainHandler)", manager)
        self.assertIn("fun startBackgroundPreflight(activity: Activity)", manager)
        self.assertIn("override fun close()", manager)
        close = manager.split("override fun close()", 1)[1].split("private fun isActiveRequestGeneration(", 1)[0]
        self.assertIn("retireBindingLocked()", close)
        self.assertIn("previous?.close()", close)

    def test_whole_module_graph_rejects_new_edges_and_scope_changes(self):
        modules = verify.MODULE_DEPENDENCIES
        for name, dependencies in modules.items():
            directory = verify.BUSINESS_DIRECTORIES.get(name, name[1:])
            build = self.root / directory / ("build.gradle" if name == ":app" else "build.gradle.kts")
            build.parent.mkdir(parents=True, exist_ok=True)
            build.write_text("dependencies {\n" + "\n".join(
                f'    {"api" if name == ":ocr" else "implementation"}(project("{dep}"))'
                for dep in dependencies) + "\n}\n", encoding="utf-8")
        settings = self.root / "settings.gradle.kts"
        settings.write_text("include(" + ", ".join(f'"{name}"' for name in modules) + ")\n"
                            + "\n".join(f'project("{name}").projectDir = file("{directory}")'
                                        for name, directory in verify.BUSINESS_DIRECTORIES.items()) + "\n",
                            encoding="utf-8")
        verify.module_graph_boundary(self.root, [])
        build = self.root / "ocr/build.gradle.kts"
        original = build.read_text(encoding="utf-8")
        for changed in (
            original.replace("api(", "implementation("),
            original.replace('project(":ocr-plugin-api")', 'project(":app")'),
            original.replace("}", '    implementation(project(":app"))\n}'),
            original.replace("}", '    testImplementation(project(":app"))\n}'),
            original.replace("}", '    api(project(":ocr-plugin-api"))\n}'),
        ):
            build.write_text(changed, encoding="utf-8")
            with self.subTest(changed=changed), self.assertRaises(AssertionError):
                verify.module_graph_boundary(self.root, [])
        build.write_text(original, encoding="utf-8")
        original = settings.read_text(encoding="utf-8")
        for changed in (
            original + 'include(":rogue")\n',
            original + 'includeBuild("rogue")\n',
            original.replace('file("business/private-messages")', 'file("business/dynamic-browsing")'),
        ):
            settings.write_text(changed, encoding="utf-8")
            with self.assertRaises(AssertionError):
                verify.module_graph_boundary(self.root, [])
        settings.write_text(original, encoding="utf-8")
        rogue = self.root / "Rogue.kt"
        rogue.write_text("class Rogue {}", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Production source outside approved module"):
            verify.module_graph_boundary(self.root, ["Rogue.kt"])

    def test_greetings_parser_cannot_own_execution_or_leak_into_runtime(self):
        module = self.root / "business/received-greetings"
        names = ("main/GreetingList.kt", "main/GreetingConfiguration.kt", "main/ReceivedGreetingsBusiness.kt",
                 "test/GreetingListTest.kt", "test/GreetingConfigurationTest.kt",
                 "test/fixtures/greeting-list.tsv", "test/fixtures/greeting-history.tsv")
        for name in names:
            file = module / name
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text("package com.freedom.business.receivedgreetings\n", encoding="utf-8")
        main = module / "main/ReceivedGreetingsBusiness.kt"
        main.write_text("fun createReceivedGreetingsBusiness(): RuntimeBusiness = TODO()\ninternal class ReceivedGreetingsBusiness {}", encoding="utf-8")
        parser = module / names[0]
        verify.received_greetings_boundary(self.root, [])
        for source in ("val x: PublicRuntime", "runtime.submitAction(auth, version, request)",
                       "import android.content.SharedPreferences"):
            parser.write_text(source, encoding="utf-8")
            with self.subTest(source=source), self.assertRaises(AssertionError):
                verify.received_greetings_boundary(self.root, [])
        parser.write_text("internal class GreetingList {}", encoding="utf-8")
        original = main.read_text(encoding="utf-8")
        for source in ("val x: ConversationReplies", "import com.freedom.business.privatemessages.createPrivateMessagesBusiness", "runtime.completeChild(auth, version, result)"):
            main.write_text(original + "\n" + source, encoding="utf-8")
            with self.subTest(source=source), self.assertRaises(AssertionError):
                verify.received_greetings_boundary(self.root, [])
        main.write_text(original, encoding="utf-8")
        bypass = self.root / "runtime/Bypass.kt"
        bypass.parent.mkdir()
        bypass.write_text("val x: GreetingList", encoding="utf-8")
        with self.assertRaises(AssertionError):
            verify.received_greetings_boundary(self.root, ["runtime/Bypass.kt"])

    def test_public_contracts_cannot_expand_outside_existing_entrypoints(self):
        for path in ("accessibility/api/AccessibilityTypes.kt", "runtime/api/RuntimeTypes.kt",
                     "ai/api/AiModels.kt", "conversation/api/ConversationData.kt", "observation/event/ObservationEvent.kt",
                     "ocr/src/main/java/com/freedom/ocr/OcrManager.kt", "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginContract.kt",
                     "ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt",
                     "reading/algorithm/ReadingPolicy.kt", "business/dynamic-browsing/main/DynamicFeed.kt"):
            verify.execution_public_symbols(path, "internal class NewlyInternal {}")
            with self.subTest(path=path), self.assertRaisesRegex(AssertionError, "Unexpected public execution implementation"):
                verify.execution_public_symbols(path, "class NewlyPublic {}")

    def test_current_physical_boundaries_are_accepted(self):
        verify.module_boundaries(self.root, verify.gesture_sources(self.root))

    def test_missing_physical_boundary_is_rejected(self):
        self.sources[1].unlink()
        with self.assertRaisesRegex(AssertionError, "Missing gesture source boundary"):
            verify.gesture_sources(self.root)

    def test_external_dependency_and_algorithm_android_import_are_rejected(self):
        for source in ("import com.freedom.ui.UiHost", "import android.graphics.Path",
                       "class Example(val lease: TaskLease)"):
            with self.subTest(source=source):
                self.sources[1].write_text(source, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.module_boundaries(self.root, self.sources)

    def test_project_dependency_is_rejected(self):
        self.build.write_text('dependencies { api (project (":app")) }', encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "External project dependency"):
            verify.module_boundaries(self.root, self.sources)

    def test_accessibility_service_contract_is_registered_once(self):
        verify.architecture(Path(__file__).resolve().parents[2])

    def test_accessibility_rejects_second_service_and_event_entry_in_any_module(self):
        for name, source in (
            ("Another.kt", "class Another : android.accessibilityservice.AccessibilityService()"),
            ("Another.java", "class Another extends android.accessibilityservice.AccessibilityService {}"),
            ("Callback.kt", "fun onAccessibilityEvent(event: Any) {}"),
            ("Lifecycle.kt", "fun onServiceConnected() {}"),
        ):
            with self.subTest(name=name):
                path = "new_module/src/main/" + name
                candidate = self.root / path
                candidate.parent.mkdir(parents=True, exist_ok=True)
                candidate.write_text(source, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.accessibility_entrypoints(self.root, [path])

    def test_accessibility_rejects_window_node_and_action_bypasses(self):
        path = "app/src/main/Bypass.kt"
        candidate = self.root / path
        candidate.parent.mkdir(parents=True, exist_ok=True)
        for source in (
            "val evidence = service.windows",
            "val evidence = getRootInActiveWindow()",
            "import android.view.accessibility.AccessibilityNodeInfo as Raw",
            "node.performAction(16)",
            "service.performGlobalAction(1)",
            "s.dispatchGesture(d, c, h)",
            "import com.freedom.accessibility.service.FreedomAccessibilityService",
            "AccessibilityAccess.installGestureHost { service, generation -> resource }",
            "AndroidGestureSystem.create(service, guard)",
            "runtime.bindGestureHost(generation, engine)",
        ):
            with self.subTest(source=source):
                candidate.write_text(source, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.accessibility_entrypoints(self.root, [path])

    def test_accessibility_preserves_only_approved_gesture_dispatch_contract(self):
        allowed = {
            "gesture/android/AndroidGestureDispatcher.kt": "service.dispatchGesture(d, c, h)",
            "gesture/execution/GestureEngine.kt": "platform.dispatchGesture(g, l, id)",
            "gesture/execution/GestureExecutionPort.kt": "fun dispatchGesture(g: Any)",
            "accessibility/query/WindowQuery.kt": "class WindowQuery(private val service: AccessibilityService, val target: String)",
            "accessibility/capture/NodeCapture.kt": "fun read(node: AccessibilityNodeInfo) = node.childCount",
            "accessibility/screenshot/ScreenshotCapture.kt": "service.takeScreenshot(display, executor, callback)",
            "gesture/android/AndroidGestureSystem.kt": "fun create(service: AccessibilityService, guard: Any) {}",
        }
        for path, content in allowed.items():
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(content, encoding="utf-8")
        verify.accessibility_entrypoints(self.root, list(allowed))
        capture = "accessibility/capture/NodeCapture.kt"
        candidate = self.root / capture
        candidate.write_text("val writable = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id in actionIds", encoding="utf-8")
        verify.accessibility_entrypoints(self.root, [capture])
        candidate.write_text("val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Node/global action bypass"):
            verify.accessibility_entrypoints(self.root, [capture])
        candidate.write_text("node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Node capture authority bypass"):
            verify.accessibility_entrypoints(self.root, [capture])
        candidate.write_text(allowed[capture], encoding="utf-8")
        query = "accessibility/query/WindowQuery.kt"
        (self.root / query).write_text("service.takeScreenshot(display, executor, callback)", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Screenshot platform bypass"):
            verify.accessibility_entrypoints(self.root, [query])
        (self.root / query).write_text(allowed[query], encoding="utf-8")
        screenshot = "accessibility/screenshot/ScreenshotCapture.kt"
        (self.root / screenshot).write_text("val evidence = service.windows", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Platform window/node bypass"):
            verify.accessibility_entrypoints(self.root, [screenshot])
        (self.root / screenshot).write_text(allowed[screenshot], encoding="utf-8")
        binder_callback = self.root / "new_module/src/main/BinderCallback.kt"
        binder_callback.parent.mkdir(parents=True, exist_ok=True)
        binder_callback.write_text("override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {}", encoding="utf-8")
        verify.accessibility_entrypoints(self.root, ["new_module/src/main/BinderCallback.kt"])
        query_path = "accessibility/query/WindowQuery.kt"
        (self.root / query_path).write_text("class Another : AccessibilityService()", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Duplicate accessibility entry"):
            verify.accessibility_entrypoints(self.root, [query_path])
        path = "gesture/execution/GestureEngine.kt"
        (self.root / path).write_text("other.dispatchGesture(g, l, id)", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Physical dispatch bypass"):
            verify.accessibility_entrypoints(self.root, [path])

    def test_base_execution_rejects_cross_role_platform_and_gesture_access(self):
        home = "app/src/main/java/com/freedom/ui/home/HomePage.kt"
        for path, source in (
            (home, "val access = AccessibilityAccess.client(context)"),
            (home, "val access: AccessibilityClient = client"),
            (home, "val nodes = access.nodeSnapshot(window)"),
            ("business/example/Bypass.kt", "val access = AccessibilityAccess.controls(context)"),
            ("runtime/control/Other.kt", "val access: AccessibilityControl = controls"),
            ("business/example/Bypass.kt", "val api: GestureApi"),
            ("app/src/main/Bypass.kt", "val guard: GestureRequestGuard"),
        ):
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
            with self.subTest(path=path, source=source), self.assertRaises(AssertionError):
                verify.accessibility_entrypoints(self.root, [path])
        (self.root / home).write_text("val access = AccessibilityAccess.controls(context)", encoding="utf-8")
        verify.accessibility_entrypoints(self.root, [home])

    def test_base_execution_rejects_reexposed_internal_types(self):
        for path, declaration in (
            ("gesture/algorithm/GestureGeometryPolicy.kt", "object GestureGeometryPolicy {}"),
            ("gesture/api/GesturePhysicalTypes.kt", "data class GesturePoint(val x: Float)"),
            ("gesture/android/AndroidGesturePathFactory.kt", "object AndroidGesturePathFactory {}"),
            ("input/execution/InputExecution.kt", "class InputExecution {}"),
            ("message/momo/MomoMessages.kt", "object MomoMessages {}"),
            ("message/separation/ContentSeparation.kt", "object ContentSeparation {}"),
        ):
            with self.subTest(path=path):
                verify.execution_public_symbols(path, "internal " + declaration)
                with self.assertRaisesRegex(AssertionError, "Unexpected public execution implementation"):
                    verify.execution_public_symbols(path, declaration)

    def test_accessibility_manifest_rejects_duplicate_missing_permission_and_metadata(self):
        declaration = """<service android:name=".service.FreedomAccessibilityService"
            android:exported="true" android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
            <intent-filter><action android:name="android.accessibilityservice.AccessibilityService"/></intent-filter>
            <meta-data android:name="android.accessibilityservice" android:resource="@xml/accessibility_service_config"/>
        </service>"""
        def manifest(body):
            return '<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application>' + body + '</application></manifest>'
        verify.assert_accessibility_manifest(manifest(declaration))
        for body in (
            declaration + declaration,
            declaration.replace(' android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"', ''),
            declaration.replace('android:resource="@xml/accessibility_service_config"', ''),
        ):
            with self.subTest(body=body):
                with self.assertRaises(AssertionError):
                    verify.assert_accessibility_manifest(manifest(body))
        verify.assert_accessibility_manifest(manifest(""), expected=False)
        with self.assertRaises(AssertionError):
            verify.assert_accessibility_manifest(manifest(declaration), expected=False)

    def test_accessibility_editor_allows_only_exact_text_write_and_runtime_owner(self):
        query = "accessibility/query/WindowQuery.kt"
        candidate = self.root / query
        candidate.parent.mkdir(parents=True, exist_ok=True)
        candidate.write_text("node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)", encoding="utf-8")
        verify.accessibility_entrypoints(self.root, [query])
        for direction in ("FORWARD", "BACKWARD"):
            metadata = "node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_" + direction + ".id }"
            candidate.write_text(metadata, encoding="utf-8")
            verify.accessibility_entrypoints(self.root, [query])
            candidate.write_text("node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_" + direction + ".id)", encoding="utf-8")
            with self.assertRaises(AssertionError):
                verify.accessibility_entrypoints(self.root, [query])
        for source in ("node.performAction(AccessibilityNodeInfo.ACTION_CLICK, arguments)",
                       "other.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)",
                       "node.performAction(16, arguments)"):
            with self.subTest(source=source):
                candidate.write_text(source, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.accessibility_entrypoints(self.root, [query])
        outside = "app/src/main/EditorBypass.kt"
        candidate = self.root / outside
        candidate.parent.mkdir(parents=True, exist_ok=True)
        for source in ("client.accessEditor(window, target, op, guard)",
                       "runtime.operateEditor(auth, page, target, op)",
                       "val guard = EditorDispatchGuard { it() }",
                       "val action = ACTION_SET_TEXT"):
            with self.subTest(source=source):
                candidate.write_text(source, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.accessibility_entrypoints(self.root, [outside])

    def test_message_parser_rejects_reverse_dependency_and_platform_control(self):
        module = self.root / "message"
        api = module / "api/MessageParser.kt"
        parser = module / "momo/MomoMessages.kt"
        tests = module / "test/MessageParserTest.kt"
        visual = module / "momo/MessageVisualOcr.kt"
        separation = module / "separation/ContentSeparation.kt"
        for path in (api, parser, tests, visual, separation):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package com.freedom.message", encoding="utf-8")
        (module / "build.gradle.kts").write_text('dependencies { implementation(project(":runtime")); implementation(project(":accessibility")); implementation(project(":ocr")) }', encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text('include(":message")', encoding="utf-8")
        (self.root / "app").mkdir()
        (self.root / "app/build.gradle").write_text("implementation project(':message')", encoding="utf-8")
        verify.message_boundary(self.root)
        for source in ("import com.freedom.ai.Model", "val x: AccessibilityClient",
                       "val runtime: PublicRuntime", "val queue: ExecutorService"):
            with self.subTest(source=source):
                parser.write_text(source, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.message_boundary(self.root)
        parser.write_text("package com.freedom.message", encoding="utf-8")
        for source in ("val page: PageSnapshot", "val bitmap: Bitmap", "val manager: OcrManager"):
            separation.write_text(source, encoding="utf-8")
            with self.assertRaises(AssertionError):
                verify.message_boundary(self.root)
        separation.write_text("package com.freedom.message", encoding="utf-8")
        (module / "build.gradle.kts").write_text('dependencies { implementation(project(":app")) }', encoding="utf-8")
        with self.assertRaises(AssertionError):
            verify.message_boundary(self.root)

    def _ocr_fixture(self):
        (self.root / "settings.gradle.kts").write_text(
            'include(":ocr-plugin-api", ":ocr-plugin")\n', encoding="utf-8")
        api = self.root / "ocr-plugin-api"
        (api / "src/main/java/com/freedom/ocr/api").mkdir(parents=True)
        (api / "src/main/aidl/com/freedom/ocr/api").mkdir(parents=True)
        (api / "build.gradle.kts").write_text(
            'android { defaultConfig { minSdk = 23 } }\nplugins { }', encoding="utf-8")
        (api / "src/main/java/com/freedom/ocr/api/Contract.kt").write_text(
            "package com.freedom.ocr.api\n", encoding="utf-8")
        (api / "src/main/aidl/com/freedom/ocr/api/IPlugin.aidl").write_text(
            "package com.freedom.ocr.api; interface IPlugin {}", encoding="utf-8")
        plugin = self.root / "ocr-plugin"
        (plugin / "src/main/java/com/freedom/ocr/plugin").mkdir(parents=True)
        (plugin / "build.gradle.kts").write_text(
            'android { defaultConfig { applicationId = "com.freedom.ocr.plugin"; minSdk = 26; targetSdk = 35 } }\n'
            'dependencies { implementation(project(":ocr-plugin-api")) }', encoding="utf-8")
        (plugin / "src/main/java/com/freedom/ocr/plugin/Service.kt").write_text(
            "package com.freedom.ocr.plugin\n", encoding="utf-8")
        tests = plugin / "src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt"
        tests.parent.mkdir(parents=True)
        tests.write_text("\n".join(f"@Test fun case{i}() {{}}" for i in range(34)), encoding="utf-8")

    def test_ocr_api_and_plugin_have_one_way_module_boundary(self):
        self._ocr_fixture()
        verify.ocr_module_boundaries(self.root)

    def test_ocr_api_rejects_heavy_runtime_and_legacy_protocol(self):
        self._ocr_fixture()
        (self.root / "ocr-plugin-api/build.gradle.kts").write_text(
            'android { defaultConfig { minSdk = 23 } }\n'
            'dependencies { implementation("com.microsoft.onnxruntime:onnxruntime-android:1.21.1") }',
            encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "lightweight protocol"):
            verify.ocr_module_boundaries(self.root)

    def test_ocr_plugin_rejects_host_reverse_dependency(self):
        self._ocr_fixture()
        (self.root / "ocr-plugin/src/main/java/com/freedom/ocr/plugin/Service.kt").write_text(
            "import com.freedom.observation.api.Observation\n", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "host/business dependency"):
            verify.ocr_module_boundaries(self.root)

    def _ocr_host_fixture(self, production_source="package com.freedom.ocr\n", test_count=9):
        self._ocr_fixture()
        host = self.root / "ocr"
        host.mkdir()
        (host / "build.gradle.kts").write_text(
            'android { defaultConfig { minSdk = 23 } }\n'
            'dependencies { api(project(":ocr-plugin-api")) }', encoding="utf-8")
        source_path = host / "src/main/java/com/freedom/ocr/Host.kt"
        source_path.parent.mkdir(parents=True)
        source_path.write_text(production_source, encoding="utf-8")
        test_path = host / "src/test/java/com/freedom/ocr/OcrHostContractTest.kt"
        test_path.parent.mkdir(parents=True)
        test_path.write_text("\n".join(f"@Test fun contract{i}() {{}}" for i in range(test_count)), encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text(
            'include(":ocr-plugin-api", ":ocr-plugin", ":ocr")\n', encoding="utf-8")
        (self.root / "app").mkdir()
        (self.root / "app/build.gradle").write_text(
            "dependencies { implementation project(':ocr') }", encoding="utf-8")

    def test_ocr_app_cannot_depend_on_plugin_apk(self):
        self._ocr_host_fixture()
        (self.root / "app/build.gradle").write_text(
            "dependencies { implementation project(':ocr'); implementation project(':ocr-plugin') }", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Main APK may not depend"):
            verify.ocr_module_boundaries(self.root)

    def test_ocr_plugin_runtime_protection_tests_cannot_be_removed(self):
        self._ocr_fixture()
        (self.root / "ocr-plugin/src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt").unlink()
        with self.assertRaisesRegex(AssertionError, "Missing OCR runtime protection tests"):
            verify.ocr_module_boundaries(self.root)

    def test_ocr_host_rejects_old_business_diagnostics_ownership(self):
        self._ocr_host_fixture("import com.freedom.core.logging.OcrObservationContext\n")
        with self.assertRaisesRegex(AssertionError, "old business diagnostics ownership"):
            verify.ocr_module_boundaries(self.root)

    def test_ocr_startup_activation_is_exclusive_and_preserves_retired_paths(self):
        self._ocr_host_fixture()
        verify.ocr_module_boundaries(self.root)
        for path, source in (
            ("ocr-plugin/src/main/AndroidManifest.xml", '<activity android:name=".OcrPluginWakeActivity"/>'),
            ("ocr-plugin-api/src/main/java/com/freedom/ocr/api/Retired.kt", 'const val ACTION_WAKE = "obsolete"'),
            ("ocr/src/main/java/com/freedom/ocr/Retired.kt", 'fun bind(allowActivityWake: () -> Boolean) {}'),
            ("app/src/main/java/com/freedom/ui/Retired.kt", 'val allowOcrActivityWake = true'),
            ("ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt", 'fun connect() { context.startActivity(intent) }'),
        ):
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
            with self.assertRaises(AssertionError):
                verify.ocr_module_boundaries(self.root)
            candidate.unlink()

        activation_sources = {
            "ocr-plugin/src/main/AndroidManifest.xml": """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application>
        <activity android:name=".OcrPluginWakeActivity" android:exported="true"
            android:excludeFromRecents="true" android:finishOnTaskLaunch="true"
            android:permission="com.freedom.permission.BIND_OCR_PLUGIN"
            android:theme="@android:style/Theme.NoDisplay">
            <intent-filter>
                <action android:name="com.freedom.ocr.plugin.action.WAKE" />
                <category android:name="android.intent.category.DEFAULT" />
            </intent-filter>
        </activity>
    </application>
</manifest>""",
            "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginWakeActivity.kt": """class OcrPluginWakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}""",
            "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt": """    internal fun activateStartupPlugin(activity: Activity) {
        check(installedVersionCode(FREEDOM_OCR_PACKAGE) != null)
        check(serviceIneligibility(service) == null)
        val component = ComponentName(FREEDOM_OCR_PACKAGE, "$FREEDOM_OCR_PACKAGE.OcrPluginWakeActivity")
        if (info.permission != OcrPluginContract.HOST_PERMISSION) return
        val intent = Intent("com.freedom.ocr.plugin.action.WAKE").setComponent(component)
        activity.startActivity(intent)
    }""",
            "ocr/src/main/java/com/freedom/ocr/OcrManager.kt": """    fun startBackgroundPreflight(activity: Activity) {
        synchronized(lock) {
            if (backgroundPreflightStarted) return
            backgroundPreflightStarted = true
            host.activateStartupPlugin(activity)
            runCatching { preflight(correlationId = requestId) }
        }
    }""",
            verify.RUNTIME_HOST: "internal fun prepareOcrAtStartup(activity: Activity) = ocrOwner.startBackgroundPreflight(activity)",
            "app/src/main/java/com/freedom/MainActivity.kt": """    override fun onResume() {
        (application as FreedomApplication).prepareOcrAtStartup(this)
    }""",
        }
        for path, source in activation_sources.items():
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
        verify.ocr_module_boundaries(self.root)
        for path, before, after in (
            ("ocr-plugin/src/main/AndroidManifest.xml", 'android:permission="com.freedom.permission.BIND_OCR_PLUGIN"', 'android:permission="other"'),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginWakeActivity.kt", "finish()", "startService(intent)"),
            ("ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt", "activity.startActivity(intent)", "activity.startActivity(intent)\n        activity.startActivity(intent)"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt", "host.activateStartupPlugin(activity)", "preflight()\n            host.activateStartupPlugin(activity)"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt", "if (backgroundPreflightStarted) return", ""),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt", "    }", "    }\n    fun recognize() { host.activateStartupPlugin(activity) }"),
            ("app/src/main/java/com/freedom/MainActivity.kt", "override fun onResume()", "fun openOcrManagement()"),
        ):
            candidate = self.root / path
            original = activation_sources[path]
            candidate.write_text(original.replace(before, after, 1), encoding="utf-8")
            with self.subTest(path=path, before=before), self.assertRaises(AssertionError):
                verify.ocr_module_boundaries(self.root)
            candidate.write_text(original, encoding="utf-8")

    def test_ocr_internal_enablement_switch_cannot_return(self):
        self._ocr_host_fixture()
        verify.ocr_module_boundaries(self.root)
        for path, source in (
            ("ocr/src/main/java/com/freedom/ocr/settings/OcrPluginSettingsStore.kt", "internal class OcrPluginSettingsStore {}"),
            ("ocr/src/main/java/com/freedom/ocr/Retired.kt", 'val preferences = "ocr_plugin_manager"'),
            ("app/src/main/java/com/freedom/ui/Retired.kt", "manager.setPluginEnabled(packageName, false)"),
            ("ocr/src/main/java/com/freedom/ocr/Retired.kt", "fun shouldRetireOcrBindingOnDisable() = true"),
        ):
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
            with self.assertRaisesRegex(AssertionError, "Retired FRDM OCR enablement switch"):
                verify.ocr_module_boundaries(self.root)
            candidate.unlink()

    def test_ocr_plugin_process_exit_is_exclusive_and_bounded(self):
        self._ocr_fixture()
        verify.ocr_module_boundaries(self.root)
        for name, call in (
            ("Retired.kt", "android.os.Process.killProcess(android.os.Process.myPid())"),
            ("Retired.kt", "kotlin.system.exitProcess(1)"),
            ("Retired.java", "System.exit(1);"),
            ("Retired.java", "Runtime.getRuntime().halt(1);"),
            ("Retired.kt", "stopSelf()"),
            ("Retired.kt", "stopSelfResult(startId)"),
            ("Retired.kt", "stopService(intent)"),
        ):
            candidate = self.root / "ocr-plugin/src/main/java/com/freedom/ocr/plugin" / name
            candidate.write_text(call, encoding="utf-8")
            with self.subTest(call=call):
                with self.assertRaisesRegex(AssertionError, "must not terminate its service or process"):
                    verify.ocr_module_boundaries(self.root)
            candidate.unlink()

        service = self.root / "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt"
        allowed = """    private fun arm() {
        val guard = Guard(onQuarantined = { fault ->
            scheduleQuarantinedProcessExit(requestId, fault)
        })
    }
    private fun scheduleQuarantinedProcessExit(requestId: String, fault: Fault) {
        RECOVERY_WATCHDOG.schedule(
            { exitQuarantinedProcess(requestId, fault) },
            OcrEngineRecoveryGuard.PROCESS_EXIT_GRACE_MS, TimeUnit.MILLISECONDS,
        )
    }
    private fun exitQuarantinedProcess(requestId: String, fault: Fault) {
        val claimed = OcrEngineRecoveryGuard.claimProcessExit(ENGINE_FAILURE, fault, releaseUnusedExit = {
            processExitMarker().delete()
        }) {
            processExitMarker().createNewFile()
        }
        if (!claimed) {
            return
        }
        android.os.Process.killProcess(android.os.Process.myPid())
    }
"""
        service.write_text(allowed, encoding="utf-8")
        verify.ocr_module_boundaries(self.root)
        for before, after in (
            ("processExitMarker().createNewFile()", "true"),
            ("OcrEngineRecoveryGuard.claimProcessExit(ENGINE_FAILURE, fault, releaseUnusedExit = {", "claimAnyFault({"),
            ("processExitMarker().delete()", "true"),
            ("if (!claimed)", "if (false)"),
            ("android.os.Process.myPid()", "otherPid"),
            ("OcrEngineRecoveryGuard.PROCESS_EXIT_GRACE_MS", "0L"),
            ("onQuarantined = { fault ->", "onSuccess = { fault ->"),
            ("    private fun arm() {", "    private fun arm() {\n        exitQuarantinedProcess(requestId, fault)"),
            ("    private fun arm() {", "    private fun arm() {\n        stopSelf()"),
        ):
            service.write_text(allowed.replace(before, after, 1), encoding="utf-8")
            with self.subTest(removed=before), self.assertRaises(AssertionError):
                verify.ocr_module_boundaries(self.root)
        service.write_text(allowed, encoding="utf-8")

    def test_ocr_host_rejects_external_page_state_callback(self):
        self._ocr_host_fixture("fun recognize(isRequestCurrent: () -> Boolean) {}")
        with self.assertRaisesRegex(AssertionError, "OCR recognition must not depend on business page state"):
            verify.ocr_module_boundaries(self.root)

    def test_screenshot_uses_existing_platform_and_runtime_authority(self):
        path = self.root / "app/src/main/ForbiddenCapture.kt"
        path.parent.mkdir(parents=True, exist_ok=True)
        for call in ("service.takeScreenshot(0, executor, callback)",
                     "service.takeScreenshotOfWindow(id, executor, callback)",
                     "client.captureWindow(window, scope, region, guard)",
                     "runtime.capturePage(auth, page, bounds)"):
            path.write_text(call, encoding="utf-8")
            with self.subTest(call=call):
                with self.assertRaises(AssertionError):
                    verify.accessibility_entrypoints(self.root, [path.relative_to(self.root).as_posix()])

    def test_screenshot_does_not_inherit_action_obstruction_guard(self):
        # Source-boundary regression; device pixels still require Android validation.
        root = Path(__file__).resolve().parents[2]
        query = (root / "accessibility/query/WindowQuery.kt").read_text(encoding="utf-8")
        capture = query.split("    fun captureWindow(", 1)[1].split("    fun nodeSnapshot(", 1)[0]
        action = query.split("    fun validateActionWindow(", 1)[1].split("    private fun validateWindow(", 1)[0]
        self.assertIn("checkObstructions = false", capture)
        self.assertIn("checkObstructions = true", action)
        self.assertNotIn("validateActionWindow(", capture)
        self.assertNotIn("maskAreas", query)
        self.assertNotIn("scopedOverlay", query)
        self.assertNotIn("fun targetWindows(", query)
        api = (root / "accessibility/api/AccessibilityTypes.kt").read_text(encoding="utf-8")
        fault = api.split("fun AccessibilityClient.readFaultScreenshot(", 1)[1]
        for retired in ("activeWindow(", "targetWindows(", "nodeSnapshot("):
            self.assertNotIn(retired, fault)
        self.assertEqual(1, fault.count("captureWindow(null, started, null, purpose"))
        self.assertEqual(1, capture.count("withWindows {"))
        self.assertEqual(1, capture.count("readFaultTarget(list, budget, allowInactive = Build.VERSION.SDK_INT >= 34"))
        fault_tree = query.split("    fun nodeSnapshot(", 1)[1].split("    fun accessEditor(", 1)[0]
        self.assertEqual(1, fault_tree.count("withWindows {"))
        self.assertEqual(1, fault_tree.count("readFaultTarget(list, budget, allowInactive = true"))
        selector = query.split("private fun readFaultTarget(", 1)[1].split("    fun captureWindow(", 1)[0]
        self.assertEqual(1, selector.count("selectFaultTarget("))
        self.assertEqual(1, selector.count("window.root"))
        self.assertIn("root.windowId != expected.windowId", selector)
        self.assertIn("pkg != targetPackage", selector)
        self.assertIn("ReadRejection.AMBIGUOUS_WINDOW", query)
        self.assertIn("windows.size > MAX_WINDOWS", query)
        self.assertIn("budget.timeAvailable()", query)
        self.assertIn("prefix.firstOrNull { it.isActive }",
                      query.split("    fun activeWindow(", 1)[1].split("    fun validateActionWindow(", 1)[0])
        self.assertNotIn("activeWindow(recheck", query)
        self.assertEqual(1, capture.count("captureScreenshot("))
        self.assertIn("validateBefore = !faultEvidence", capture)
        budget = (root / "accessibility/query/ReadBudget.kt").read_text(encoding="utf-8")
        self.assertIn("purpose == CapturePurpose.FAULT_EVIDENCE -> faultScreenshot", budget)
        self.assertIn("!screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes", budget)
        nodes = api.split("fun AccessibilityClient.readFaultNodes(", 1)[1].split("fun AccessibilityClient.readFaultScreenshot(", 1)[0]
        self.assertEqual(1, nodes.count("nodeSnapshot(null, includeText = true, purpose = CapturePurpose.FAULT_EVIDENCE"))
        self.assertNotIn("activeWindow(", nodes)
        self.assertNotIn("captureWindow(", nodes)
        self.assertEqual(1, query.count("captureNodeTree("))
        self.assertIn("context.priorWindow == window", fault)
        self.assertIn("context.pageVersion?.takeIf", fault)
        host = (root / "app/src/main/java/com/freedom/FreedomApplication.kt").read_text(encoding="utf-8")
        runtime = (root / "runtime/control/PublicRuntimeImpl.kt").read_text(encoding="utf-8")
        self.assertNotIn("observationSceneContext", host)
        self.assertNotIn("observationSceneContext", runtime)
        self.assertNotIn("ORIGIN_ENDED", host)
        self.assertNotIn("originCurrent", host)
        reader = (root / "accessibility/screenshot/ScreenshotCapture.kt").read_text(encoding="utf-8")
        for retired in ("requiresDisplayScopeCheck", "intersectScreenshotBounds", "CapturePurpose", "maskAreas", "postMasks", "Canvas(", "Region("):
            self.assertNotIn(retired, reader)
        self.assertIn("service.takeScreenshotOfWindow", reader)
        self.assertIn("service.takeScreenshot(Display.DEFAULT_DISPLAY", reader)
        self.assertIn("windowIsolated = displayMetrics == null", reader)

    def test_ai_rejects_reverse_dependency_and_network_bypass(self):
        module = self.root / "ai"
        (module / "api").mkdir(parents=True)
        (module / "config").mkdir()
        (module / "generation").mkdir()
        (module / "test").mkdir()
        (module / "build.gradle.kts").write_text("dependencies { }", encoding="utf-8")
        for name in ("api/AiModels.kt", "api/AiModelSystem.kt", "config/AiSettingsStore.kt",
                     "generation/AiProtocol.kt", "generation/AiHttp.kt", "test/AiModelSystemTest.kt"):
            (module / name).write_text("package com.freedom.ai", encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text('include(":ai")', encoding="utf-8")
        (self.root / "app").mkdir()
        (self.root / "app/build.gradle").write_text("implementation project(':ai')", encoding="utf-8")
        verify.ai_boundary(self.root)
        for content in ("import com.freedom.runtime.api.PublicRuntime\n", "fun send() = URL.openConnection()"):
            (module / "api/AiModels.kt").write_text(content, encoding="utf-8")
            with self.assertRaises(AssertionError):
                verify.ai_boundary(self.root)

    def test_conversation_rejects_reverse_dependency_and_storage_bypass(self):
        module = self.root / "conversation"
        for name in ("api/ConversationModels.kt", "api/ConversationData.kt", "storage/ConversationState.kt",
                     "storage/EncryptedConversationStorage.kt", "test/ConversationDataTest.kt"):
            path = module / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package com.freedom.conversation", encoding="utf-8")
        (module / "build.gradle.kts").write_text("dependencies { }", encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text('include(":conversation")', encoding="utf-8")
        (self.root / "app").mkdir()
        (self.root / "app/build.gradle").write_text("implementation project(':conversation')", encoding="utf-8")
        verify.conversation_boundary(self.root)
        path = module / "api/ConversationData.kt"
        for source in ("import com.freedom.ai.api.AiModelSystem", "val runtime: PublicRuntime",
                       "val file = AtomicFile(path)", "fun call() = URL.openConnection()"):
            path.write_text(source, encoding="utf-8")
            with self.assertRaises(AssertionError):
                verify.conversation_boundary(self.root)
        path.write_text("package com.freedom.conversation", encoding="utf-8")
        host = self.root / "app/src/main/Other.kt"
        host.parent.mkdir(parents=True)
        host.write_text("val store = ConversationData(context)", encoding="utf-8")
        with self.assertRaises(AssertionError):
            verify.conversation_boundary(self.root)

    def test_message_transaction_cannot_create_parallel_authority_or_module_owners(self):
        module = self.root / "transactions"
        for name in ("message/MessageTransaction.kt", "message/MomoComposer.kt", "test/MessageTransactionTest.kt",
                     "navigation/Navigation.kt", "page/MessageInbox.kt", "page/PageTree.kt", "profile/ProfileTransaction.kt",
                     "action/TransactionAction.kt",
                     "conversation/ConversationTransaction.kt", "test/PublicTransactionTest.kt",
                     "dynamic/DynamicContent.kt", "dynamic/DynamicReadingPage.kt", "dynamic/DynamicReadingTransaction.kt",
                     "dynamic/DynamicText.kt", "dynamic/PersonalDynamicTransaction.kt", "test/DynamicReadingTest.kt",
                     *("test/fixtures/" + name for name in ("feed.tsv", "detail-empty.tsv", "detail-few.tsv", "detail-many.tsv", "detail-text.tsv", "detail-scrolled.tsv", "detail-bottom.tsv", "image-empty.tsv", "image-rich.tsv", "image-comments.tsv", "video.tsv"))):
            path = module / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package com.freedom.transactions.message", encoding="utf-8")
        dependencies = (":runtime", ":accessibility", ":gesture", ":input", ":message", ":ai", ":conversation", ":ocr", ":reading")
        (module / "build.gradle.kts").write_text("\n".join('implementation(project("%s"))' % x for x in dependencies), encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text('include(":transactions")', encoding="utf-8")
        (self.root / "app").mkdir()
        (self.root / "app/build.gradle").write_text("implementation project(':transactions')", encoding="utf-8")
        verify.transaction_boundary(self.root)
        path = module / "message/MessageTransaction.kt"
        for source in ("import com.freedom.ai.generation.AiHttp", "runtime.requestAdmission(id)",
                       "runtime.authorizeChild(parent, version, child, callback)", "val storage = ConversationData(context)",
                       "val engine = GestureEngine()", "runtime.operateEditor(auth, page, target, op)",
                       "import com.freedom.transactions.navigation.Navigation", "runtime.submitAction(auth, version, request)"):
            path.write_text(source, encoding="utf-8")
            with self.subTest(source=source):
                with self.assertRaises(AssertionError):
                    verify.transaction_boundary(self.root)
        path.write_text("package com.freedom.transactions.message", encoding="utf-8")
        detail = module / "conversation/ConversationTransaction.kt"
        detail.write_text("runtime.authorizeChild(parent, version, child, callback)", encoding="utf-8")
        verify.transaction_boundary(self.root)
        for name in ("profile/ProfileTransaction.kt", "conversation/ConversationTransaction.kt"):
            candidate = module / name
            candidate.write_text("runtime.submitAction(auth, version, request)", encoding="utf-8")
            with self.assertRaises(AssertionError):
                verify.transaction_boundary(self.root)
            candidate.write_text("package com.freedom.transactions", encoding="utf-8")

        consumer = module / "action/TransactionAction.kt"
        consumer.write_text("import com.freedom.transactions.navigation.Navigation", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "must not depend on navigation"):
            verify.transaction_boundary(self.root)
        consumer.write_text("import com.freedom.transactions.profile.ProfileTransaction", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Action consumer dependency bypass"):
            verify.transaction_boundary(self.root)
        consumer.write_text("package com.freedom.transactions.action", encoding="utf-8")
        navigation = module / "navigation/Navigation.kt"
        navigation.write_text("internal class ActionStep {}", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Duplicate action consumer or checkpoint"):
            verify.transaction_boundary(self.root)
        navigation.write_text("internal class PageTree {}", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Duplicate shared page tree"):
            verify.transaction_boundary(self.root)
        navigation.write_text("internal enum class ReturnSource { CHAT }", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Retired navigation page API"):
            verify.transaction_boundary(self.root)
        navigation.write_text("fun chatBackControl() = null", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Navigation must not own dedicated return locators"):
            verify.transaction_boundary(self.root)
        navigation.write_text("package com.freedom.transactions.navigation", encoding="utf-8")
        tree = module / "page/PageTree.kt"
        tree.write_text("import com.freedom.transactions.navigation.Navigation", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Shared page dependency bypass"):
            verify.transaction_boundary(self.root)
        tree.write_text("package com.freedom.transactions.page", encoding="utf-8")
        old_inbox = module / "navigation/MessageInbox.kt"
        old_inbox.write_text("package com.freedom.transactions.navigation", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Retired navigation inbox path"):
            verify.transaction_boundary(self.root)
        old_inbox.unlink()
        adapter = module / "dynamic/DynamicText.kt"
        adapter.write_text("import com.freedom.runtime.api.CaptureRuntime\nimport com.freedom.ocr.OcrRecognition", encoding="utf-8")
        verify.transaction_boundary(self.root)
        adapter.write_text("import com.freedom.runtime.api.PublicRuntime", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Dynamic OCR must remain read-only"):
            verify.transaction_boundary(self.root)

    def test_independent_capability_rejects_owner_and_cross_role_access(self):
        for path, source in (
            ("transactions/message/MessageTransaction.kt", "val ai: AiConfiguration"),
            ("app/src/main/Other.kt", "val ai = AiModelSystem.forProcess(context)"),
            ("business/example/Example.kt", "val data: ConversationReplies"),
            ("transactions/message/MessageTransaction.kt", "val data: ConversationVisits"),
            ("transactions/message/MessageTransaction.kt", "val data: VisitRounds"),
            ("transactions/conversation/ImageSendTransaction.kt", "val data: PrivateReplyFollowUps"),
            ("transactions/conversation/ImageSendTransaction.kt", "data.withdrawPrivateFollowUps(scope, false, true)"),
            (verify.RUNTIME_HOST, "conversationData.withdrawPrivateFollowUps(scope, false, true)"),
            ("business/private-messages/main/PrivateMessagesBusiness.kt", "data.withdrawPrivateFollowUps(scope, false, true)"),
            ("business/private-messages/main/PrivateMessagesBusiness.kt", "val data: PrivateReplyFollowUps"),
            ("app/src/main/java/com/freedom/ui/Other.kt", "val data: PrivateReplyFollowUps"),
            ("business/private-messages/main/PrivateMessagesBusiness.kt", "val data: VisitRounds"),
            ("runtime/control/PublicRuntimeImpl.kt", "val checkpoint: VisitRoundCheckpoint"),
            ("business/example/Example.kt", "val ocr: OcrManagement"),
            ("business/example/Example.kt", "host.activateStartupPlugin(activity)"),
            ("app/src/main/java/com/freedom/ui/Other.kt", "app.prepareOcrAtStartup(activity)"),
            ("message/api/MessageParser.kt", "val ocr = OcrManager.shared(context, 1)"),
            ("app/src/main/Other.kt", "val host: OcrPluginHost"),
            (verify.RUNTIME_HOST, "Thread({ ocrOwner.preflight() }).start()"),
            ("app/src/main/java/com/freedom/ui/Other.kt", "ocrOwner.startBackgroundPreflight()"),
            ("business/example/Example.kt", "val observation = Observation(root)"),
            ("app/src/main/java/com/freedom/MainActivity.kt", "observation?.close()"),
        ):
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
            with self.subTest(path=path, source=source), self.assertRaises(AssertionError):
                verify.independent_capability_boundary(self.root, [path])
        allowed = {
            "transactions/message/MessageTransaction.kt": "val ai: AiReplyGenerator; val data: ConversationReplies; val ocr: OcrRecognition",
            "transactions/conversation/ConversationTransaction.kt": "val followUps: PrivateReplyFollowUps; followUps.withdrawPrivateFollowUps(scope, false, true)",
            "business/example/Example.kt": "val visits: ConversationVisits; val ocr: OcrRecognition",
            "app/src/main/IndependentImageReader.kt": "val recognizer: OcrRecognition",
            "business/received-greetings/main/ReceivedGreetingsBusiness.kt": "val visits: VisitRounds; val round: VisitRoundCheckpoint",
            "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt": "val manager: OcrManagement",
            verify.RUNTIME_HOST: "internal fun prepareOcrAtStartup(activity: Activity) = ocrOwner.startBackgroundPreflight(activity)",
        }
        for path, source in allowed.items():
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
        verify.independent_capability_boundary(self.root, list(allowed))
        diagnostic = self.root / "runtime/control/PublicRuntimeImpl.kt"
        diagnostic.parent.mkdir(parents=True, exist_ok=True)
        diagnostic.write_text('check(ready) { "Observation sink must be installed once before start" }', encoding="utf-8")
        verify.independent_capability_boundary(self.root, ["runtime/control/PublicRuntimeImpl.kt"])
        diagnostic.write_text("val owner = Observation.forProcess(root)", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Observation host bypass"):
            verify.independent_capability_boundary(self.root, ["runtime/control/PublicRuntimeImpl.kt"])

    def test_observation_semantic_factories_preserve_host_submission_boundary(self):
        # Exercise the actual migrated host and the existing observation gate,
        # then remove each connection independently. No production test hook.
        source_root = Path(__file__).resolve().parents[2]
        import shutil
        shutil.copytree(source_root / "observation", self.root / "observation",
                        ignore=shutil.ignore_patterns("build", ".gradle"))
        for path in ("settings.gradle.kts", "app/build.gradle", "app/src/main/AndroidManifest.xml",
                     verify.RUNTIME_HOST, "app/src/main/java/com/freedom/MainActivity.kt",
                     "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt",
                     "ocr/src/main/java/com/freedom/ocr/OcrRuntimeFacts.kt",
                     "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt",
                     "ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
                     "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
                     "ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt",
                     "ocr-plugin/src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt",
                     "ai/api/AiModelSystem.kt", "ai/generation/AiHttp.kt",
                     "transactions/message/MessageTransaction.kt",
                     "input/api/TextInput.kt", "input/execution/InputExecution.kt"):
            target = self.root / path
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source_root / path, target)
        verify.observation(self.root)
        host = self.root / verify.RUNTIME_HOST
        original = host.read_text(encoding="utf-8")
        for before, after in (
            ("ConversationData.forProcess(this, observationOwner?.let", "ConversationData.forProcess(this, requireNotNull(observationOwner).let"),
            ("onStarted = source?.let", "onStarted = requireNotNull(source).let"),
            ("observation = source?.let { archive ->", "observation = requireNotNull(source).let { archive ->"),
            ("archive.submit(it, runtimeHandoff = true)", "archive.removedSubmit(it, runtimeHandoff = true)"),
            ("val observation = source ?: return@result", "val observation = requireNotNull(source)"),
            ("observe = observationOwner?.let { source ->", "observe = requireNotNull(observationOwner).let { source ->"),
            ("ObservationRecord.fromMessage(", "removedMessageProjection("),
            ("publishRuntimeVisual(fact,", "removedRuntimeVisual(fact,"),
            ("SourceEventNature.valueOf(fact.nature.name)", "SourceEventNature.NORMAL"),
            ("ObservationNature.valueOf(fact.nature.name)", "ObservationNature.NORMAL"),
            ("val archiveFactSink: ((RuntimeFact) -> Unit)? = observation?.let { source ->", "val archiveFactSink: ((RuntimeFact) -> Unit)? = requireNotNull(observation).let { source ->"),
            ("segmentSink = archiveFactSink", "segmentSink = null"),
            ("archiveSink = archiveFactSink", "archiveSink = null"),
            ("uiSink = { fact ->\n                publishRuntimeVisual", "uiSink = observation?.let { source -> { fact ->\n                publishRuntimeVisual"),
            ("uiSink = { fact ->\n                val origin = parseRoundScope", "uiSink = source?.let { { fact ->\n                val origin = parseRoundScope"),
            ("submitRuntimeObservation(source, fact, platform)", "removedRuntimeProjection(source, fact, platform)"),
            ("val record = ObservationRecord.fromRuntime(", "val record = removedRuntimeMapping("),
            ("source.submit(record, fact.faultContext", "source.removedSubmit(record, fact.faultContext"),
            ("uiSink = { event ->", "uiSink = observation?.let { { event ->"),
            ("diagnosticSink = observation?.let { source ->", "diagnosticSink = requireNotNull(observation).let { source ->"),
            ("ocrObservationRecords(event).forEach", "removedOcrProjection(event).forEach"),
            ("onConnectionChanged = {", "onConnectionChanged = observation?.let { {"),
            ("sink = observation?.let { source ->", "sink = requireNotNull(observation).let { source ->"),
            ("ObservationRecord.fromAccessibility(", "removedAccessibilityMapping("),
            ("source.submit(\n                        ObservationRecord.fromAccessibility(",
             "source.removedSubmit(\n                        ObservationRecord.fromAccessibility("),
        ):
            self.assertIn(before, original)
            host.write_text(original.replace(before, after, 1), encoding="utf-8")
            with self.subTest(removed=before), self.assertRaises(AssertionError):
                verify.observation(self.root)
        host.write_text(original, encoding="utf-8")
        for path, before, after in (
            ("transactions/message/MessageTransaction.kt",
             "uiSink.takeIf { messageProgressEvidence(outcome, reason) }", "uiSink"),
            ("transactions/message/MessageTransaction.kt",
             "if (visual == null && observe == null) return", "if (false) return"),
            ("transactions/message/MessageTransaction.kt",
             "framePhase = phase.takeIf { observe != null }", "framePhase = phase"),
            ("input/api/TextInput.kt",
             "onStarted = onStarted?.let", "onStarted = requireNotNull(onStarted).let"),
            ("input/api/TextInput.kt",
             "onSegmentConfirmed = onSegmentConfirmed?.let", "onSegmentConfirmed = requireNotNull(onSegmentConfirmed).let"),
            ("input/execution/InputExecution.kt",
             "onStarted: (() -> Unit)? = null", "onStarted: () -> Unit = {}"),
            ("ai/api/AiModelSystem.kt",
             "if (observation != null) attributes() else emptyMap()", "attributes()"),
            ("ai/api/AiModelSystem.kt",
             "transport.call(snapshot, payload, { validity() == null }, observation != null,",
             "transport.call(snapshot, payload, { validity() == null }, true,"),
            ("ai/generation/AiHttp.kt",
             "if (observe != null && includeObservationFields) System.nanoTime()",
             "if (observe != null) System.nanoTime()"),
            ("ai/generation/AiHttp.kt",
             "observe?.invoke(code, if (includeObservationFields)", "observe?.invoke(code, if (true)"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, diagnosticSink != null)",
             "putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, true)"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "val requestAttempt = 1.takeIf { uiSink != null || diagnosticSink != null }",
             "val requestAttempt = 1"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "private fun requestConnectionRecovery(",
             "private fun ignoredConnectionLoss("),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "host.awaitVerifiedReconnect(",
             "host.awaitAutomaticReconnect("),
            ("ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt",
             "handshakeGate.awaitHandshake(deadlineElapsedMs",
             "unboundedHandshake(deadlineElapsedMs"),
            ("ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt",
             "installationFailure(plugin)?.let { failure ->",
             "ignoredInstallationFailure(plugin)?.let { failure ->"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "override fun preflight(correlationId: String?): InstalledOcrPlugin {",
             "override fun preflight(correlationId: String?): InstalledOcrPlugin {\n        releaseBinding()"),
            ("ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt",
             "verifiedProxyGeneration = -1L\n                        latch.countDown()",
             "verifiedProxyGeneration = -1L\n                        pendingConnectionLoss = null\n                        latch.countDown()"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "if (diagnosticSink != null && requestGeneration < 0L)",
             "if (requestGeneration < 0L)"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "if (!operationGate.acquire(0L))", "if (!operationGate.acquire(1L))"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "activeRequestGeneration++\n            activeRequestId?.let",
             "activeRequestGeneration++\n            retireBindingLocked()\n            activeRequestId?.let"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "OcrPluginContract.REQUEST_BUSY_SIGNAL -> OcrPluginFailureKind.BUSY_DEFERRED",
             "OcrPluginContract.REQUEST_BUSY_SIGNAL -> OcrPluginFailureKind.UNKNOWN"),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             'val requestId = if (diagnosticSink != null) "startup-${requestSequence.incrementAndGet()}" else null',
             'val requestId = "startup-${requestSequence.incrementAndGet()}"'),
            ("ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
             "override fun connectionStatus()",
             "fun discoverInstalledPluginsWithDiagnostics()\n    override fun connectionStatus()"),
            ("app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt",
             "networkWorker.submit {\n            val result = runCatching { installer.loadLatestReleases() }",
             "worker.submit {\n            val result = runCatching { installer.loadLatestReleases() }"),
            ("app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt",
             "publishManagerSnapshot(current.copy(",
             "publishManagerSnapshot(earlierSnapshot.copy("),
            ("app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt",
             "observeConnectionChanges { refreshManager(loadCatalog = false) }",
             "observeConnectionChanges { refreshManager(loadCatalog = true) }"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt",
             'journals[requestId]?.append("WARN", message())', 'journals[requestId]?.append("WARN", "unused")'),
            ("ocr-plugin/src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt",
             "Log.deadlineSignalStarting(requestId) {", "Log.deadlineSignalStarting(requestId,"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "getBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, true)",
             "getBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, false)"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "includeResultPerformance = false).map", "includeResultPerformance = true).map"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "if (includeResultPerformance && index == 0)", "if (index == 0)"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             'requestId, "REQUEST_PERFORMANCE",', 'requestId, "REMOVED_PERFORMANCE",'),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "OcrPluginContract.EXTRA_QUAD,", '"removed_quad",'),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "if (epoch == null || !requestSlot.tryEnter()) {", "if (false) {"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "Log.closeRejectedRequest(options.extras)", "Unit"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt",
             "requestDescriptor(extras)?.close()", "Unit"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "requestSlot.leave()", "requestSlot.release()"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "if (!lifecycle.isCurrent(token))", "if (false)"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "if (!lifecycle.isCurrent(epoch))", "if (false)"),
            ("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
             "private val engineLock = Any()", "private val otherLock = Any()"),
        ):
            target = self.root / path
            source = target.read_text(encoding="utf-8")
            self.assertIn(before, source)
            target.write_text(source.replace(before, after, 1), encoding="utf-8")
            with self.subTest(removed=before), self.assertRaises(AssertionError):
                verify.observation(self.root)
            target.write_text(source, encoding="utf-8")
        activity = self.root / "app/src/main/java/com/freedom/MainActivity.kt"
        original_activity = activity.read_text(encoding="utf-8")
        activity.write_text(original_activity.replace(
            "observation = (application as FreedomApplication).observationOwner",
            "observation = Observation.forProcess(File(filesDir, \"observation\"))", 1), encoding="utf-8")
        with self.assertRaises(AssertionError):
            verify.observation(self.root)
        activity.write_text(original_activity, encoding="utf-8")
        event = self.root / "observation/event/ObservationEvent.kt"
        original_event = event.read_text(encoding="utf-8")
        for before, after in (
            ("nonFaultNature = nature.takeUnless { it == ObservationNature.FAULT }",
             "nonFaultNature = ObservationNature.NORMAL"),
            ("faultClass = ObservationFailureClass.UNKNOWN.takeIf { nature == ObservationNature.FAULT }",
             "faultClass = ObservationFailureClass.UNKNOWN"),
        ):
            self.assertIn(before, original_event)
            event.write_text(original_event.replace(before, after, 1), encoding="utf-8")
            with self.subTest(removed=before), self.assertRaises(AssertionError):
                verify.observation(self.root)
        event.write_text(original_event +

                         "\nimport com.freedom.runtime.api.RuntimeFact\n", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Observation reverse dependency"):
            verify.observation(self.root)

    def test_independent_capability_rejects_reexposure(self):
        contract = "conversation/api/ConversationData.kt"
        fixture = self.root / contract
        fixture.parent.mkdir(parents=True, exist_ok=True)
        source = (verify.ROOT / contract).read_text(encoding="utf-8")
        fixture.write_text(source, encoding="utf-8")
        verify.independent_capability_boundary(self.root, [contract])
        needle = "fun withdrawPrivateFollowUps(scope: ConversationScope, image: Boolean, interception: Boolean): Progress"
        self.assertIn(needle, source)
        fixture.write_text(source.replace(needle, needle + "\n    fun forcePrivateFollowUp(): Progress", 1),
                           encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Independent capability expansion: PrivateReplyFollowUps"):
            verify.independent_capability_boundary(self.root, [contract])
        fixture.write_text(source.replace(needle, "", 1), encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Independent capability expansion: PrivateReplyFollowUps"):
            verify.independent_capability_boundary(self.root, [contract])
        path = "ai/config/Store.kt"
        candidate = self.root / path
        candidate.parent.mkdir(parents=True, exist_ok=True)
        candidate.write_text("internal class Store {}", encoding="utf-8")
        verify.independent_capability_boundary(self.root, [path])
        candidate.write_text("class Store {}", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Unexpected public execution implementation"):
            verify.independent_capability_boundary(self.root, [path])
        path = "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt"
        candidate = self.root / path
        candidate.parent.mkdir(parents=True, exist_ok=True)
        candidate.write_text("internal class OcrPluginHost {}\ninternal class BoundOcrPlugin {}", encoding="utf-8")
        verify.independent_capability_boundary(self.root, [path])
        candidate.write_text("class OcrPluginHost {}\ninternal class BoundOcrPlugin {}", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Internal implementation exposed"):
            verify.independent_capability_boundary(self.root, [path])

    def test_runtime_capability_rejects_host_and_cross_role_access(self):
        api = self.root / "runtime/api/RuntimeTypes.kt"
        api.parent.mkdir(parents=True, exist_ok=True)
        api.write_text(
            "interface RuntimeControl { fun start(); fun stop(); fun isRunning() }\n"
            "interface PageEvidence { fun isPageCurrent() }\n"
            "interface PageAccess : PageEvidence { fun requestPage(); fun isCurrent() }\n"
            "interface EditorRuntime : PageAccess { fun operateEditor() }\n"
            "interface CaptureRuntime : PageEvidence { fun capturePage() }\n"
            "interface PublicRuntime : PageAccess { fun authorizeChild(); fun completeChild(); "
            "fun release(); fun submitAction(); fun submitClosingNavigation(); fun reportPageFact(); fun reportWaitFact(); fun gestureCoordinates() }",
            encoding="utf-8",
        )
        verify.runtime_capability_boundary(self.root, [])
        original = api.read_text(encoding="utf-8")
        api.write_text(original.replace("fun operateEditor()", "fun operateEditor(); fun stop()"), encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Runtime capability expansion"):
            verify.runtime_capability_boundary(self.root, [])
        api.write_text(original.replace("fun operateEditor()", "fun operateEditor(); fun currentPage()"), encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Runtime capability expansion"):
            verify.runtime_capability_boundary(self.root, [])
        api.write_text(original, encoding="utf-8")
        for name, code in (
            ("input/api/Bypass.kt", "val runtime: PublicRuntimeImpl"),
            ("message/api/Bypass.kt", "val runtime: EditorRuntime"),
            ("business/example/Bypass.kt", "val runtime: RuntimeControl"),
            ("business/example/Bypass.kt", "val state = runtime.runIndicator()"),
            ("app/src/main/java/com/freedom/ui/Bypass.kt", "val runtime: PublicRuntime"),
            ("input/api/Bypass.kt", "val runtime: CaptureRuntime"),
            ("business/example/Bypass.kt", "runtime.submitClosingNavigation(lease, version, request, destination, locate)"),
            ("business/example/Bypass.kt", "runtime.refreshPage()"),
            ("business/example/Bypass.kt", "runtime.currentPage(auth)"),
            ("business/example/Bypass.kt", "val oldRead = runtime::refreshPage"),
            ("business/example/Bypass.kt", "runtime.observePage()"),
        ):
            path = self.root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(code, encoding="utf-8")
            with self.subTest(name=name, code=code), self.assertRaises(AssertionError):
                verify.runtime_capability_boundary(self.root, [name])
            path.unlink()

    def test_business_capability_rejects_implementation_and_host_bypass(self):
        cases = (
            ("business/private-messages/main/Inbox.kt", "class ExposedInbox {}"),
            ("business/dynamic-browsing/main/DynamicFeed.kt", "class ExposedFeed {}"),
            ("app/src/main/java/com/freedom/ui/Other.kt", "val business = createDynamicBrowsingBusiness(runtime, capture, ocr)"),
            ("business/example/Example.kt", "val navigation = createComponentReturn(runtime)"),
            ("transactions/navigation/Navigation.kt", "enum class ReturnSource { CHAT }"),
            ("transactions/profile/ProfileTransaction.kt", "class ProfileTransaction {}"),
            ("business/example/Example.kt", "val child: MessageTransaction"),
            ("app/src/main/java/com/freedom/ui/Other.kt", "val business = createPrivateMessagesBusiness(runtime, data, factory)"),
            ("app/src/main/java/com/freedom/ui/Other.kt", "val child: ConversationTransaction"),
            (verify.RUNTIME_HOST, "child.execute(auth, request)"),
            (verify.RUNTIME_HOST, "fun messageTransaction(target: MessageTarget): MessageTransaction = factory(target)"),
            ("app/src/main/java/com/freedom/ui/home/HomePage.kt", "(context.applicationContext as FreedomApplication).ocrManager"),
        )
        for path, source in cases:
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
            with self.subTest(path=path, source=source), self.assertRaises(AssertionError):
                verify.business_capability_boundary(self.root, [path])
        positives = {
            "transactions/navigation/Navigation.kt": ("interface ComponentReturn {\n    fun onActionResult(receipt: Receipt)\n"
                "    fun returnTo(): PageSnapshot?\n}\ninternal class ComponentReturnImpl : ComponentReturn"),
            "app/src/main/java/com/freedom/ui/home/HomePage.kt": "(context.applicationContext as FreedomApplication).runtime",
            "business/example/Example.kt": "val child: ConversationTransaction",
            verify.RUNTIME_HOST: "private fun messageTransaction(target: MessageTarget): MessageTransaction = createMessageTransaction(target)",
        }
        for path, source in positives.items():
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(source, encoding="utf-8")
        verify.business_capability_boundary(self.root, list(positives))

        # Previously permitted but retired consumers must no longer import or
        # construct the public return adapter, even through a qualified name.
        for path in ("transactions/dynamic/DynamicReadingTransaction.kt",
                     "business/nearby-browse/main/NearbyBrowseBusiness.kt"):
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            for source in (
                "import com.freedom.transactions.navigation.ComponentReturn",
                "import com.freedom.transactions.navigation.createComponentReturn",
                "private val navigation = com.freedom.transactions.navigation.createComponentReturn(runtime)",
            ):
                candidate.write_text(source, encoding="utf-8")
                with self.subTest(path=path, source=source), self.assertRaisesRegex(AssertionError, "Component return access bypass"):
                    verify.business_capability_boundary(self.root, [path])
            candidate.unlink()

        # Actual consumers retain their existing capability.
        for path, prefix in (
            ("business/received-greetings/main/ReceivedGreetingsBusiness.kt", ""),
            ("business/dynamic-browsing/main/DynamicBrowsingBusiness.kt",
             "internal class DynamicBrowsingBusiness {}\nfun createDynamicBrowsingBusiness(): RuntimeBusiness = TODO()\n"),
        ):
            candidate = self.root / path
            candidate.parent.mkdir(parents=True, exist_ok=True)
            candidate.write_text(prefix + "private val navigation = createComponentReturn(runtime)", encoding="utf-8")
            verify.business_capability_boundary(self.root, [path])

        # The nearby-specific import gate independently rejects the same old
        # permissions while continuing to allow its profile visit contract.
        nearby = self.root / "business/nearby-browse"
        main = nearby / "main"
        main.mkdir(parents=True, exist_ok=True)
        (main / "NearbyPage.kt").write_text("package com.freedom.business.nearbybrowse", encoding="utf-8")
        test = nearby / "test/NearbyPageTest.kt"
        test.parent.mkdir(parents=True, exist_ok=True)
        test.write_text("", encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text("", encoding="utf-8")
        (self.root / "app/build.gradle").write_text("", encoding="utf-8")
        (self.root / verify.RUNTIME_HOST).write_text("runtimeImpl.register(createNearbyBrowseBusiness(runtimeImpl) { })", encoding="utf-8")
        candidate = main / "NearbyBrowseBusiness.kt"
        allowed = "import com.freedom.transactions.profile.ProfileVisitTransaction"
        candidate.write_text(allowed, encoding="utf-8")
        verify.nearby_browse_boundary(self.root)
        for symbol in ("ComponentReturn", "createComponentReturn"):
            candidate.write_text(allowed + "\nimport com.freedom.transactions.navigation." + symbol, encoding="utf-8")
            with self.subTest(symbol=symbol), self.assertRaisesRegex(AssertionError, "Nearby dependency bypass"):
                verify.nearby_browse_boundary(self.root)

    def test_private_messages_retirement_rejects_remaining_process_reference(self):
        (self.root / "settings.gradle.kts").write_text("", encoding="utf-8")
        host = self.root / verify.RUNTIME_HOST
        host.parent.mkdir(parents=True)
        (self.root / "app/build.gradle").write_text("", encoding="utf-8")
        host.write_text("import com.freedom.business.privatemessages.PrivateMessagesBusiness", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "removal leaves production references"):
            verify.private_messages_boundary(self.root)
        host.write_text("package com.freedom", encoding="utf-8")
        verify.private_messages_boundary(self.root)

    def test_private_messages_rejects_reverse_or_implementation_dependencies(self):
        module = self.root / "business/private-messages"
        for name in ("main/Inbox.kt", "main/PrivateMessagesBusiness.kt", "test/PrivateMessagesBusinessTest.kt"):
            path = module / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package com.freedom.business.privatemessages", encoding="utf-8")
        (module / "build.gradle.kts").write_text('implementation(project(":runtime"))\nimplementation(project(":accessibility"))\nimplementation(project(":gesture"))\nimplementation(project(":transactions"))\nimplementation(project(":conversation"))', encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text('include(":private-messages")\nproject(":private-messages").projectDir = file("business/private-messages")', encoding="utf-8")
        (self.root / "app").mkdir(exist_ok=True)
        (self.root / "app/build.gradle").write_text("implementation project(':private-messages')", encoding="utf-8")
        verify.private_messages_boundary(self.root)
        source = module / "main/Inbox.kt"
        source.write_text("import com.freedom.runtime.control.PublicRuntimeImpl", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Private messages implementation dependency"):
            verify.private_messages_boundary(self.root)
        source.write_text("package com.freedom.business.privatemessages", encoding="utf-8")
        reverse = self.root / "runtime/api/Reverse.kt"
        reverse.parent.mkdir(parents=True, exist_ok=True)
        reverse.write_text("import com.freedom.business.privatemessages.PrivateMessagesBusiness", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Reverse private messages dependency"):
            verify.private_messages_boundary(self.root)

    def test_reading_rejects_platform_or_project_dependencies(self):
        module = self.root / "reading"
        for name in ("algorithm/ReadingPolicy.kt", "test/ReadingPolicyTest.kt"):
            path = module / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package com.freedom.reading", encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text('include(":reading")', encoding="utf-8")
        build = module / "build.gradle.kts"
        build.write_text('plugins { id("org.jetbrains.kotlin.jvm") }', encoding="utf-8")
        verify.reading_boundary(self.root)
        build.write_text('plugins { id("org.jetbrains.kotlin.jvm") }\ndependencies { implementation(project(":runtime")) }', encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "Reading must not depend"):
            verify.reading_boundary(self.root)
        build.write_text('plugins { id("org.jetbrains.kotlin.jvm") }', encoding="utf-8")
        candidate = module / "algorithm/ReadingPolicy.kt"
        for code in ("import android.view.View", "import com.freedom.runtime.api.PublicRuntime", "val x = java.io.File(\"x\")"):
            candidate.write_text(code, encoding="utf-8")
            with self.subTest(code=code), self.assertRaises(AssertionError):
                verify.reading_boundary(self.root)

    def test_dynamic_browsing_rejects_private_implementation_and_platform_ownership(self):
        module = self.root / "business/dynamic-browsing"
        for name in ("main/DynamicFeed.kt", "main/DynamicBrowsingBusiness.kt", "test/DynamicFeedTest.kt",
                     "test/fixtures/mixed-ad.tsv", "test/fixtures/mixed-room.tsv"):
            path = module / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package com.freedom.business.dynamicbrowsing", encoding="utf-8")
        (self.root / "settings.gradle.kts").write_text('include(":dynamic-browsing")\nproject(":dynamic-browsing").projectDir = file("business/dynamic-browsing")', encoding="utf-8")
        (module / "build.gradle.kts").write_text('implementation(project(":runtime"))\nimplementation(project(":accessibility"))\nimplementation(project(":gesture"))\nimplementation(project(":transactions"))\nimplementation(project(":ocr"))\nimplementation(project(":reading"))', encoding="utf-8")
        host = self.root / verify.RUNTIME_HOST
        host.parent.mkdir(parents=True, exist_ok=True)
        app = self.root / "app/build.gradle"
        dependency = "implementation project(':dynamic-browsing')"
        registration = ("import com.freedom.business.dynamicbrowsing.createDynamicBrowsingBusiness\n"
                        "runtimeImpl.register(createDynamicBrowsingBusiness(runtimeImpl, runtimeImpl, ocrOwner))")
        app.write_text(dependency, encoding="utf-8")
        host.write_text(registration, encoding="utf-8")
        verify.dynamic_browsing_boundary(self.root)
        for invalid in ("package com.freedom", registration + "\n" + registration,
                        registration.replace("ocrOwner", "otherOwner")):
            host.write_text(invalid, encoding="utf-8")
            with self.subTest(invalid=invalid), self.assertRaises(AssertionError):
                verify.dynamic_browsing_boundary(self.root)
        host.write_text(registration, encoding="utf-8")
        app.write_text("", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "not packaged"):
            verify.dynamic_browsing_boundary(self.root)
        app.write_text(dependency, encoding="utf-8")
        source = module / "main/DynamicFeed.kt"
        for code in ("import com.freedom.runtime.control.PublicRuntimeImpl", "import android.view.View", "val x = ScheduledExecutorService()", "import com.freedom.runtime.api.CaptureRuntime"):
            source.write_text(code, encoding="utf-8")
            with self.subTest(code=code), self.assertRaises(AssertionError):
                verify.dynamic_browsing_boundary(self.root)

        source.write_text("package com.freedom.business.dynamicbrowsing", encoding="utf-8")
        source.write_text("import com.freedom.ocr.OcrRecognition", encoding="utf-8")
        verify.dynamic_browsing_boundary(self.root)
        source.write_text("package com.freedom.business.dynamicbrowsing", encoding="utf-8")
        # Removal must leave neither build references nor process entry calls.
        import shutil
        shutil.rmtree(module)
        (self.root / "settings.gradle.kts").write_text("", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "removal leaves build registration"):
            verify.dynamic_browsing_boundary(self.root)
        app.write_text("", encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "removal leaves production references"):
            verify.dynamic_browsing_boundary(self.root)
        host.write_text("package com.freedom", encoding="utf-8")
        verify.dynamic_browsing_boundary(self.root)
