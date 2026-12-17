# Tilemaps: palette, painting, TMX and scene integration

Tilemap Studio is the engine's tilemap editor. It is separate from the normal 2D background workflow: a scene can still use a background image or the old tilemap element, and a Tilemap Studio map is added on top as a MAP element plus colliders and objects.

Open it in the editor from **Elements → Tilemap Studio**, from the 2D create panel, or with the command palette (`Mapa de teselas`). The AI uses the `tilemap` tool; the files are plain JSON, so they are also visible in `files`.

## Files

| Path | Content |
| --- | --- |
| `tiles/palette.json` | Tile palette: tile size, categories and assets. |
| `tiles/images/...` | Images imported into the project palette. |
| `maps/<name>.json` | Map document (size, tile size, background, layers). |
| `images/maps/<name>.tmx` | Exported orthogonal map with an embedded tileset. |
| `images/maps/<name>_tiles.png` | Atlas built from the tiles used by visible layers. |
| `images/maps/<name>_objs/...` | One cropped PNG per exported object. |

The palette asset fields are: `id`, `name`, `category`, `image` (project-relative, forward slashes), `sx`, `sy`, `sw`, `sh` (source rectangle in pixels), `tileW`, `tileH`, `solid`, `role`, `autotile`. Categories default to `Bloque`, `Deco`, `Actor`, `Útil`, `Ítem`, `Arma`.

A map has `name`, `tileW`, `tileH`, `width`, `height`, `background` (`#RRGGBB`) and `layers`. Built-in layers are `Terreno`, `Deco` (tiles), `Colision` (manual cells) and `Objetos` (placed objects). Extra tile layers are allowed. A tile cell stores an asset id or `""`; collision cells store `"1"` or `"0"`. Tile layers also store a parallel `flags` array with the per-cell mirror/rotation (bit 0 = flip horizontally, bit 1 = flip vertically, bits 2-3 = clockwise quarter turns).

## `tilemap` tool

The tool takes `ops` (a batch) or one operation object. Results are `{op, ok, info|error, ...}` in `results` order.

```json
{"ops":[{"op":"list"}]}
{"ops":[{"op":"create","name":"nivel1","width":40,"height":22,"tile_w":16,"tile_h":16,"background":"#1B3A42"}]}
{"ops":[{"op":"import","source":"tiles/images/grass.png","name":"grass","category":"Bloque","tile_w":16,"tile_h":16,"solid":true}]}
{"ops":[{"op":"paint","map":"nivel1","layer":"Terreno","asset":"grass","rect":{"x":0,"y":18,"w":40,"h":4}}]}
{"ops":[{"op":"paint","map":"nivel1","layer":"Terreno","asset":"grass","cells":[[0,0],[1,0],[2,0]]}]}
{"ops":[{"op":"paint","map":"nivel1","layer":"Terreno","asset":"grass","line":{"x0":2,"y0":2,"x1":12,"y1":8}}]}
{"ops":[{"op":"paint","map":"nivel1","layer":"Terreno","asset":"grass","rect":{"x":4,"y":4,"w":2,"h":2},"flip_h":true,"rotate":1}]}
{"ops":[{"op":"erase","map":"nivel1","layer":"Terreno","rect":{"x":10,"y":10,"w":3,"h":2}}]}
{"ops":[{"op":"paint","map":"nivel1","layer":"Colision","rect":{"x":0,"y":18,"w":40,"h":4}}]}
{"ops":[{"op":"paint","map":"nivel1","layer":"Objetos","asset":"player","x":3,"y":17}]}
{"ops":[{"op":"export","map":"nivel1"}]}
{"ops":[{"op":"add_to_scene","map":"nivel1"}]}
```

- `list`: returns `maps`, palette `categories` and `assets`, and the palette tile size. Call it before naming an asset.
- `create`: fails if `maps/<name>.json` exists unless `overwrite:true`. Defaults: 30x18 cells, palette tile size, background `#1B3A42`.
- `paint`: target `layer` defaults to `Terreno`, or to `Objetos` when the asset has a role. Coordinates are cells, origin top-left, x right, y down. Use `x`/`y`, `cells`, `rect` or `line` (`{x0,y0,x1,y1}`, inclusive). On `Colision`, paint writes solid cells. On `Objetos`, paint places one object per cell (replacing an object already there). Optional `flip_h`, `flip_v` and `rotate` (0-3 quarter turns clockwise) mirror/rotate the painted tiles; the result reports `flags`.
- `erase`: same coordinates; removes tiles, clears collision, or removes objects.
- `import`: `source` is a project-relative or absolute image path. The image is copied to `tiles/images/` and an asset is added. `sw`/`sh` default to `tile_w`/`tile_h`; set `sx`/`sy`/`sw`/`sh` to cut a region. `solid` defaults to true for category `Bloque`. `role` is one of `player`, `enemy`, `chest`, `flag`, `item`, `spawn`.
- `export`: saves the JSON, builds the atlas and TMX, and reports `tmx`, `atlas`, `tiles`, `colliders`, `objects`.
- `add_to_scene`: exports first, then adds the map to the current scene and saves the project. It returns the new MAP element name and counts.

## Collision

A cell is solid when the manual `Colision` layer has `"1"` **or** a visible tile layer contains an asset with `solid:true`. The exporter greedily merges solid cells into rectangles: they become TMX collision objects and invisible STATIC BOX colliders in the scene. Set `solid:true` on floors, walls and blocks; leave decorations and pickups non-solid.

## Objects and roles

Objects placed on `Objetos` copy the asset's `role`:

- `player`: DYNAMIC body, the player start. The first one is used by the preview.
- `enemy`: DYNAMIC body.
- `chest`, `flag`, `item`, `spawn`: STATIC sensor (no physical blocking).

The preview uses a player/spawn object (or a player-role asset painted on a tile layer) and treats `flag` as the goal, `item` as a pickup and `enemy` as a hazard. Export writes each object as a cropped sprite and a TMX object. `add_to_scene` creates one element per object.

## Autotiles

`autotile:true` means the asset's source is a 4x4 block of `tileW`x`tileH` cells starting at `sx`/`sy`. The editor and exporter pick a variant from the neighbours that use the same asset: north=1, east=2, south=4, west=8, then `col = mask % 4`, `row = mask / 4`. Paint the whole connected area with the same asset; do not mix two ground assets if they should connect.

## Scene integration and runtime

`add_to_scene` adds:

- a `MAP` element whose map property points at `/maps/<name>.tmx`;
- merged invisible STATIC BOX colliders for the effective collision grid;
- one element per object: `player`/`enemy` DYNAMIC, the rest STATIC sensors.

It saves the project. To change the map later, edit it in Tilemap Studio and call `add_to_scene` again (delete the old map element and colliders first if you do not want duplicates), or export only and point the MAP element at the new TMX.

The old 2D background workflow is untouched: keep using a background image or the existing tilemap element when a full Studio map is not needed.

## Editor conveniences

- **Tiles**: the toolbar has a line tool next to rect, brush mirror H/V and 90 degree rotate (long press a mirror button to reset the transform). Painting, rect, line, fill and drag and drop all use the brush transform, and the info pill shows it (`H`, `V`, `90°`...). The eyedropper also picks the transform of the cell.
- **Palette search**: the search box filters the palette by asset name or category across all categories; the `+` card imports images as usual.
- **Layers**: the layer dialog shows the used cell count and can duplicate (tiles and collision) or clear any layer; duplicated layers keep their cells and transforms.
- **Minimap**: when the map is larger than the viewport, a minimap appears in the top-right corner; tap or drag on it to jump around the map.
- **Stamps (`Patrones`)**: select a region with the `Mover` tool (tap a tile; the connected cells of that tile get selected), then press the copy button (or Menu > *Guardar selección como patrón*). The stamp is saved in the palette category `Patrones` as a block of cells (holes stay empty) and persisted in `tiles/palette.json` (`pattern: {w, h, cells, flags}`). Select it and paint: the whole block is written to the active tile layer, one undo step per gesture, with the current brush transform composed on every cell. Stamps do not own an image, so export/TMX keep using the original assets.
- **Export**: transforms are baked into the atlas, so the TMX and the runtime show exactly what the editor shows; only the used autotile variants are packed.

## Tips

- Import a single-tile PNG per asset first; use `sw`/`sh`/`sx`/`sy` for sheets.
- Keep one tile size per map (`tile_w`/`tile_h`), normally 8, 16 or 32.
- Paint collision only where the automatic `solid` assets are not enough (slopes, invisible walls).
- `export` is safe to call repeatedly; it overwrites the map JSON, TMX and atlas.
- If a tool fails, read this topic again and call `list` to check the real asset ids, map names and categories.
