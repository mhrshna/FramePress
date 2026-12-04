<p align="center">
  <img src="src/main/resources/assets/shaderflight/icon.png" width="128" height="128" alt="FramePress icon">
</p>

<h1 align="center">FramePress</h1>

<p align="center">Repeatable FPS benchmarks for Minecraft Java Edition.</p>

<p align="center">
  <a href="https://github.com/mhrshna/FramePress/releases/latest">Download</a> ·
  <a href="https://github.com/mhrshna/FramePress/issues">Report an issue</a> ·
  <a href="docs/README.ru.md">Русский</a>
</p>

<p align="center">
  <a href="https://www.curseforge.com/minecraft/mc-mods/framepress"><img alt="Download on CurseForge" src="https://img.shields.io/badge/CurseForge-Download-F16436?logo=curseforge&amp;logoColor=white"></a>
  <img alt="Minecraft 26.3" src="https://img.shields.io/badge/Minecraft-26.3-477a40">
  <img alt="Fabric" src="https://img.shields.io/badge/Loader-Fabric-c5b495">
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-785789">
</p>

## What it does

FramePress flies a camera along a saved route and measures rendering performance. Use the same route to compare Iris shader packs, graphics settings, or optimization mods. A shaders-off run is available with or without Iris.

- **Repeatable flights.** Save camera positions and viewing angles per world and dimension. Each configuration gets one continuous flight with the HUD and hand hidden.
- **FPS measurements.** Compare average FPS and 1% low for the whole flight. Enable point measurements for routes with four or more markers.
- **Shareable reports.** Keep JSON reports, combine past runs, and export a self-contained interactive HTML chart. Reports include settings such as resolution, render distance, and whether Voxy or Distant Horizons was enabled.
- **English and Russian.** Menus and generated charts follow the game language, with English as the fallback.

## Install

1. Set up Minecraft Java Edition **26.3** with **Java 25**, **Fabric Loader 0.19.5 or later**, and **Fabric API for 26.3**.
2. Place the FramePress JAR from [Releases](https://github.com/mhrshna/FramePress/releases/latest) in your profile’s `mods` folder. If upgrading from Shader Flight Bench, replace the previous JAR.
3. For shader benchmarks, install [Iris](https://github.com/IrisShaders/Iris) and its compatible Sodium version, then put the shader packs you want to test in `shaderpacks`.

FramePress is client-side. On multiplayer servers, automatic movement requires spectator mode and permission to use `/tp`. Routes within the loaded area can run without those permissions.

## Run a benchmark

1. Join a world and press **F8** to start recording a route.
2. Move to each marker, aim the camera, and press **F9** to save the position and viewing angles.
3. Save the route from the **F8** menu. Open benchmark setup, select shader packs or the shaders-off baseline, and choose a flight speed.
4. Start the run. Open the report or chart when it finishes. Use **Report history** to compare earlier runs.

The starting area warms up before FPS sampling begins. On longer flights, streaming terrain along the route is part of the measurement. Saved routes and reports live under `shader-flight-bench/` in your Minecraft profile and can be opened from the corresponding in-game menus.

## Build from source

With JDK 25 and Gradle 9.8 installed, run:

```sh
gradle build
```

The JAR is written to `build/libs/`. On Windows, `./build-installed.ps1` can also build from the matching dependencies in a local Minecraft installation.
