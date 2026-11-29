# C++ API (projects created with language C++)

Use this topic only when `configs/project.json` says `"language": "cpp"` (compiler `ndk-clang`). C++ is for native game code. Scenes, elements, UI, physics and input are still edited in the editor; the C++ runtime is small on purpose.

## Files

| Path | Content |
|---|---|
| `cpp/main.cpp` | Starter file. Defines `lumina::update(float deltaSeconds)`. |
| `cpp/main.h` | Your declarations. |
| `cpp/lumina_game.h` | Generated on export: the C++ API declarations. |
| `cpp/lumina_user_bridge.cpp` | Generated on export: JNI bridge that calls `lumina::update`. |
| `cpp/lumina_runtime.cpp` | Generated on export: provides `lumina::log` and `lumina::version`. |
| `cpp/CMakeLists.txt`, `cpp/lumina_project.json` | Generated on export by the editor. Do not edit by hand. |

C++ sources are compiled with NDK clang, C++17, into `lumina_user_game`. Do not create `.java`, `java/` or `Events/` files for C++ game logic.

## API

```cpp
#include "lumina_game.h"

namespace lumina {
void update(float deltaSeconds); // called once per frame while the game runs
void log(const char* message);   // Android log (Logcat)
const char* version();           // C++ runtime version
}
```

- There must be exactly ONE definition of `lumina::update` in the whole project. Do not define it in two `.cpp` files.
- `lumina::log` writes to the Android log. It does not show a toast.
- `lumina::version()` returns a version string.

## What C++ cannot do yet

C++ does not expose scenes, elements, sprites, physics, UI, touch or keyboard. There is no `Engine`, `Entity`, `Find`, `Sprite`, `Input`, `GameObject`, Unity API or Unreal API. If the user asks for gameplay that needs those, explain the limit and use events/blocks, behaviors or Java in the editor. Do not invent C++ APIs that do not exist in `lumina_game.h`.

## Example

```cpp
#include "lumina_game.h"

namespace lumina {
void update(float deltaSeconds) {
    (void)deltaSeconds;
    log("Nebulon C++ frame");
}
}
```

If you need state, keep it in a `static` or an anonymous namespace in the same `.cpp`:

```cpp
#include "lumina_game.h"

namespace {
float elapsed = 0.0f;
}

namespace lumina {
void update(float deltaSeconds) {
    elapsed += deltaSeconds;
    if (elapsed > 1.0f) {
        elapsed = 0.0f;
        log("one second");
    }
}
}
```

## Export

On export the editor copies the project, generates `cpp/lumina_game.h`, `cpp/lumina_user_bridge.cpp`, `cpp/CMakeLists.txt` and `cpp/lumina_project.json`, then packs the project. GitHub Actions compiles it with NDK clang. The app loads the result as `lumina_user_game` and calls `NativeUserGame.update(deltaSeconds)` every frame.
