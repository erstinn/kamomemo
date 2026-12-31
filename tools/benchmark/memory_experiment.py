#!/usr/bin/env python3
"""For one experiment only: lets the benchmark choose how ONNX Runtime keeps its memory.

off: as it is in the app. arena: it keeps what it needed. shrink: the same, but the network that
finds lines gives it back after each picture. default: it also plans ahead for each size of picture.
"""

from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent


def patch(path, *changes):
    file = ROOT / path
    text = file.read_text()
    for old, new in changes:
        if text.count(old) != 1:
            raise SystemExit(f"{path}: not found once: {old}")
        text = text.replace(old, new)
    file.write_text(text)


patch(
    "core/src/jvmMain/kotlin/io/github/erstinn/kamomemo/core/ocr/OnnxNetwork.kt",
    ("options.setMemoryPatternOptimization(false)", 'options.setMemoryPatternOptimization(way == "default")'),
    ("options.setCPUArenaAllocator(false)", 'options.setCPUArenaAllocator(way != "off")'),
    ("    private val session", """    private val way = System.getProperty("kamomemo.way", "off")
    private val runOptions = OrtSession.RunOptions().also {
        if (way == "shrink" && threads > 1) it.addRunConfigEntry("memory.enable_memory_arena_shrinkage", "cpu:0")
    }
    private val session"""),
    ("session.run(mapOf(this.input to tensor))", "session.run(mapOf(this.input to tensor), runOptions)"),
)
patch(
    "app/src/androidTest/kotlin/io/github/erstinn/kamomemo/OcrBenchmark.kt",
    ("        val reader = JapaneseTextReader(context)\n", """        System.setProperty("kamomemo.way", InstrumentationRegistry.getArguments().getString("way") ?: "off")
        val reader = JapaneseTextReader(context)
"""),
)
patch(
    "iosApp/KamoMemo/OnnxNetworks.swift",
    ("        try check(ort.DisableMemPattern(options))\n", """        let way = ProcessInfo.processInfo.environment["KAMOMEMO_WAY"] ?? "off"
        if way != "default" { try check(ort.DisableMemPattern(options)) }
"""),
    ("        try check(ort.DisableCpuMemArena(options))\n", """        if way == "off" { try check(ort.DisableCpuMemArena(options)) }
        if way == "shrink" && threads > 1 {
            try check(ort.CreateRunOptions(&runOptions))
            try check(ort.AddRunConfigEntry(runOptions, "memory.enable_memory_arena_shrinkage", "cpu:0"))
        }
"""),
    ("    private var memory: OpaquePointer?\n", "    private var memory: OpaquePointer?\n    private var runOptions: OpaquePointer?\n"),
    ("ort.Run(session, nil,", "ort.Run(session, runOptions,"),
)
