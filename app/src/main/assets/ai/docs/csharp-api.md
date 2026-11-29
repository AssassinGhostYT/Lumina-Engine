# C# API (projects created with language C#)

Use this topic only when `configs/project.json` says `"language": "csharp"` (compiler `roslyn`). C# scripts run through the embedded Mono/.NET host. Scenes, elements, UI, physics and input are still edited in the editor.

## Files

| Path | Content |
|---|---|
| `scripts/Player.cs` | Starter script. |
| `scripts/*.cs` | Your C# files. All `.cs` files in `scripts/` are compiled together. |

Do not create `.java`, `.cpp`, `java/` or `cpp/` files for C# game logic. The Java backend of the engine is hidden and is not the user's code.

## Namespace and API

```csharp
using System;
using Nebulon;
```

### Engine

| Member | Meaning |
|---|---|
| `Engine.Version` | Engine version string. |
| `Engine.IsGameRunning` | True while a game scene is running. |
| `Engine.SceneName` | Name of the running scene. |
| `Engine.DeltaTime` | Seconds since the previous frame of the running scene. |
| `Engine.Input` | Touch/keyboard state (see below). |
| `Engine.Find(string name)` | Finds an element by name; returns `Entity` or `null`. |
| `Engine.ChangeScene(string scene)` | Opens another scene. |
| `Engine.Destroy(string name)` | Destroys an element. |
| `Engine.PlaySound(string sound)` | Plays a sound from `sounds/`, e.g. `"jump.ogg"`. |
| `Engine.StopSound(string sound)` | Stops a sound. |
| `Engine.PauseSound(string sound)` | Pauses a sound. |
| `Engine.LoopSound(string sound, bool loop)` | Sets looping. |
| `Engine.Log(object)` / `Engine.LogWarning(object)` / `Engine.LogError(object)` | Writes to the C# console/log. |

### Entity

`Entity` is a reference to an element by name. Members: `Name`, `Exists`, `X`, `Y`, `Z`, `Position` (`Vector2`), `Position3D` (`Vector3`), `Rotation`, `RotationX`, `RotationY`, `RotationZ`, `Scale`, `ScaleX`, `ScaleY`, `ScaleZ`, `Width`, `Height`, `Alpha`, `Visible`, `Is3D`, `SetPosition(x,y)`, `SetPosition(x,y,z)`, `Move(x,y)`, `Move(x,y,z)`, `SetRotation(x,y,z)`, `SetScale(x,y,z)`, `Destroy()`, `ToString()`.

2D elements use pixels (origin bottom-left). 3D elements use meters. `Rotation` values are degrees.

### Input

`Engine.Input.IsKeyDown(string)` and `IsKeyDown(int)`; `IsKeyJustPressed(string)` and `IsKeyJustPressed(int)`; `IsButtonPressed(int)`; `IsTouched`; `JustTouched`; `TouchX`; `TouchY`. Key names are LibGDX names such as `"A"`, `"SPACE"`, `"LEFT"`, `"W"`.

### Vector2 / Vector3

`Vector2` has public `X`, `Y` and `Vector2.Zero`. `Vector3` has public `X`, `Y`, `Z` and `Vector3.Zero`.

## Entry point

```csharp
using System;
using Nebulon;

public class Player
{
    void Start()
    {
        Engine.Log("Hola desde C# " + Engine.Version);
        Entity player = Engine.Find("Player");
        if (player != null) player.Y += 10;
    }

    void Update()
    {
        if (Engine.Input.IsKeyDown("A")) Engine.Log("izquierda");
    }
}
```

The host looks for a static `Main`, then a static `Run`, then `Start`/`Update` on the first class. It invokes `Start()` once and then `Update()` ONCE with `0.016`. There is no automatic per-frame loop in C# yet: do not promise that `Update()` runs every frame. For per-frame gameplay use events, behaviors or Java in the editor.

`Engine.Find` only works while a game is running. If the game is not running, `Engine.IsGameRunning` is false and scene calls fail with a clear error.

## Run and process

The Run C# button compiles all `scripts/*.cs` with Roslyn and executes them in the isolated `:csharp` process (`CSharpRunActivity`). A Mono/Roslyn native crash therefore does not close the editor or the running game. The result and the C# console appear in a dialog.

## Limitations

- No Unity API: no `UnityEngine`, `MonoBehaviour`, `GameObject`, `Transform`, `Rigidbody`, prefabs or coroutines.
- No per-frame callbacks, collision callbacks or scene events in C# yet.
- C# cannot replace Java event logic; it can read and modify the running scene through the `Engine` API above.
- If a member is not listed here, it does not exist. Say so instead of inventing it.
