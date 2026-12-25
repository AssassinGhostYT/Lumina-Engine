package com.lumina.engine.runtime.behaviors.lib;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.lumina.engine.runtime.Utils.PlayerItem;
import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BehaviorInfo;
import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.Exclusive;
import com.lumina.engine.runtime.behaviors.Header;
import com.lumina.engine.runtime.behaviors.Param;
import com.lumina.engine.runtime.behaviors.Support3D;
import com.lumina.engine.runtime.d3.Object3D;
import com.lumina.engine.runtime.d3.World3D;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.PriorityQueue;

/**
 * Grid navigation with A*: builds a local walkable grid around the agent and the target, marks the elements that
 * block the way and walks the shortest path. Good for enemies, NPCs and point-and-click characters.
 */
@BehaviorInfo(name = "NavMesh Agent 3D", icon = "map-marker-path", category = "Movement", targets = BehaviorInfo.Target.THREE_D,
		types = {"OBJ3D"}, events = {"onPathFound(int points)", "onArrived()", "onPathFailed()"},
		desc = "Finds a path around obstacles with A* and walks to the target. Rebuilds the path when the target moves or the agent gets stuck.")
@Exclusive("movement")
public class NavMeshAgent3D extends Behavior {
	@Header("Target")
	@Param(desc = "Element to reach (the player, a marker, a point of interest).")
	public PlayerItem target;
	@Param(desc = "Rebuild the path while the target keeps moving.")
	public boolean followMovingTarget = true;
	@Param(desc = "Seconds between path rebuilds when the target moves.", unit = "s", min = 0.1f, max = 5, step = 0.1f)
	public float repathTime = 0.6f;

	@Header("Navigation grid")
	@Param(desc = "Grid cell size in meters. Smaller = more precise but slower.", unit = "m", min = 0.25f, max = 5, step = 0.25f)
	public float cellSize = 1f;
	@Param(desc = "Maximum number of cells per side (performance limit).", min = 8, max = 160, step = 4)
	public int maxCells = 64;
	@Param(desc = "Extra clearance around the agent so it does not clip corners.", unit = "m", min = 0, max = 3, step = 0.05f)
	public float agentRadius = 0.45f;
	@Param(desc = "Obstacles lower than this are treated as ground you can step on.", unit = "m", min = 0, max = 3, step = 0.05f)
	public float maxStepHeight = 0.45f;
	@Param(desc = "Extra margin around the start/target area.", unit = "m", min = 0, max = 20, step = 0.5f)
	public float margin = 3f;

	@Header("Motion")
	@Param(desc = "Movement speed.", unit = "m/s", min = 0, max = 100, step = 0.1f)
	public float speed = 3f;
	@Param(desc = "How fast it reaches its speed (0 = at once).", unit = "1/s", min = 0, max = 40, step = 0.5f)
	public float acceleration = 8f;
	@Param(desc = "Turning speed.", unit = "deg/s", min = 0, max = 1000, step = 10)
	public float turnSpeed = 540f;
	@Param(desc = "Stops this close to each path point.", unit = "m", min = 0.05f, max = 5, step = 0.05f)
	public float arriveDistance = 0.35f;
	@Param(desc = "Extra heading when the model faces +Z instead of -Z.", unit = "deg", min = -180, max = 180)
	public float modelYawOffset = 0;
	@Param(desc = "Clip while walking (empty = none).")
	public String walkClip = "walk";
	@Param(desc = "Clip while standing (empty = none).")
	public String idleClip = "idle";

	private final Support3D.Walker walker = new Support3D.Walker();
	private final Support3D.Clips clips = new Support3D.Clips();
	private final Vector3 goal = new Vector3(), start = new Vector3();
	private final ArrayList<Vector3> path = new ArrayList<Vector3>();
	private int pathIndex;
	private float repath;
	private boolean moving, failed, stopped, wantsPath;

	@Block(label = "go to element", desc = "Builds a path to the element and starts walking.", category = "NavMesh agent 3D", args = {"element"})
	public void goTo(PlayerItem p) {
		target = p;
		repath = 0;
		failed = false;
		moving = true;
		stopped = false;
		wantsPath = true;
	}

	@Block(label = "stop navigation", desc = "Stops where it is.", category = "NavMesh agent 3D", args = {})
	public void stopNavigation() {
		moving = false;
		stopped = true;
		wantsPath = false;
		path.clear();
		pathIndex = 0;
	}

	@Block(label = "is navigating", desc = "True while it follows a path.", category = "NavMesh agent 3D", args = {})
	public boolean isNavigating() {
		return moving && !path.isEmpty();
	}

	@Block(label = "path point count", desc = "Number of points in the current path.", category = "NavMesh agent 3D", args = {})
	public int getPathPointCount() {
		return path.size();
	}

	@Block(label = "path failed", desc = "True when the last search found no way to the target.", category = "NavMesh agent 3D", args = {})
	public boolean isPathFailed() {
		return failed;
	}

	@Override
	public void onStart() {
		if (target != null) goTo(target);
	}

	@Override
	public void onUpdate(float dt) {
		Object3D o = obj();
		World3D w = world3d();
		if (o == null || w == null || dt <= 0 || target == null) return;
		dt = Math.min(dt, 0.05f);
		if (!Behavior.pos3(item, start)) return;
		if (!Behavior.pos3(target, goal)) return;
		repath -= dt;
		boolean again = followMovingTarget && repath <= 0 && (moving || failed || horizontal(start, goal) > arriveDistance * 1.5f);
		if (!stopped && (wantsPath || again)) {
			wantsPath = false;
			repath = Math.max(0.1f, repathTime);
			buildPath(w);
		}
		if (path.isEmpty()) {
			walker.stop(w, item, dt, true, agentRadius);
			clips.play(o, idleClip, true, 1, 0.2f);
			return;
		}
		while (pathIndex < path.size() && horizontal(start, path.get(pathIndex)) <= arriveDistance) pathIndex++;
		if (pathIndex >= path.size()) {
			moving = false;
			path.clear();
			pathIndex = 0;
			walker.stop(w, item, dt, true, agentRadius);
			clips.play(o, idleClip, true, 1, 0.2f);
			fire("onArrived");
			return;
		}
		Vector3 next = path.get(pathIndex);
		float left = walker.toward(w, item, next, speed, acceleration, turnSpeed, dt, true, 0, modelYawOffset, Math.max(0.15f, agentRadius));
		clips.play(o, walker.speedNow > 0.1f ? walkClip : idleClip, true, 1, 0.2f);
		if (left <= arriveDistance) pathIndex++;
	}

	private float horizontal(Vector3 a, Vector3 b) {
		float dx = a.x - b.x, dz = a.z - b.z;
		return (float) Math.sqrt(dx * dx + dz * dz);
	}

	private void buildPath(World3D w) {
		path.clear();
		pathIndex = 0;
		failed = false;
		float spanX = Math.abs(goal.x - start.x) + margin * 2f;
		float spanZ = Math.abs(goal.z - start.z) + margin * 2f;
		float span = Math.max(spanX, spanZ);
		float cs = Math.max(0.05f, Math.max(cellSize, span / Math.max(4, maxCells - 1)));
		float minX = Math.min(start.x, goal.x) - margin, minZ = Math.min(start.z, goal.z) - margin;
		int gw = Math.max(2, (int) Math.ceil(spanX / cs) + 1), gd = Math.max(2, (int) Math.ceil(spanZ / cs) + 1);
		int n = gw * gd;
		boolean[] blocked = new boolean[n];
		Object3D me = obj();
		for (Object3D other : w.objects) {
			if (other == null || other == me || other == target || !other.isVisible()) continue;
			float top = other.getBottomY() + other.getSizeY();
			if (top <= start.y + maxStepHeight) continue;
			if (other.getBottomY() > start.y + 2.5f) continue;
			float hx = Math.abs(other.getSizeX()) * 0.5f + agentRadius;
			float hz = Math.abs(other.getSizeZ()) * 0.5f + agentRadius;
			markBox(blocked, gw, gd, minX, minZ, cs, other.position.x, other.position.z, hx, hz);
		}
		int sx = MathUtils.clamp((int) ((start.x - minX) / cs), 0, gw - 1);
		int sz = MathUtils.clamp((int) ((start.z - minZ) / cs), 0, gd - 1);
		int gx = MathUtils.clamp((int) ((goal.x - minX) / cs), 0, gw - 1);
		int gz = MathUtils.clamp((int) ((goal.z - minZ) / cs), 0, gd - 1);
		int startIdx = sz * gw + sx, goalIdx = gz * gw + gx;
		blocked[startIdx] = false;
		if (blocked[goalIdx]) goalIdx = nearestFree(blocked, gw, gd, gx, gz);
		if (goalIdx < 0) {
			fail();
			return;
		}
		int[] gScore = new int[n];
		int[] prev = new int[n];
		boolean[] closed = new boolean[n];
		Arrays.fill(gScore, Integer.MAX_VALUE);
		Arrays.fill(prev, -1);
		PriorityQueue<int[]> open = new PriorityQueue<int[]>((a, b) -> Integer.compare(a[1], b[1]));
		gScore[startIdx] = 0;
		open.add(new int[]{startIdx, heuristic(startIdx, goalIdx, gw)});
		int[] dx = {1, -1, 0, 0, 1, 1, -1, -1};
		int[] dz = {0, 0, 1, -1, 1, -1, 1, -1};
		boolean found = false;
		while (!open.isEmpty()) {
			int idx = open.poll()[0];
			if (idx == goalIdx) { found = true; break; }
			if (closed[idx]) continue;
			closed[idx] = true;
			int cx = idx % gw, cz = idx / gw;
			for (int k = 0; k < 8; k++) {
				int nx = cx + dx[k], nz = cz + dz[k];
				if (nx < 0 || nz < 0 || nx >= gw || nz >= gd) continue;
				int ni = nz * gw + nx;
				if (blocked[ni] || closed[ni]) continue;
				if (dx[k] != 0 && dz[k] != 0) {
					if (blocked[cz * gw + nx] || blocked[nz * gw + cx]) continue;
				}
				int cost = (dx[k] != 0 && dz[k] != 0) ? 14 : 10;
				int tentative = gScore[idx] + cost;
				if (tentative < gScore[ni]) {
					gScore[ni] = tentative;
					prev[ni] = idx;
					open.add(new int[]{ni, tentative + heuristic(ni, goalIdx, gw)});
				}
			}
		}
		if (!found) {
			fail();
			return;
		}
		int cur = goalIdx;
		ArrayList<Integer> cells = new ArrayList<Integer>();
		while (cur != -1) {
			cells.add(cur);
			if (cur == startIdx) break;
			cur = prev[cur];
		}
		for (int i = cells.size() - 2; i >= 0; i--) {
			int idx = cells.get(i);
			int cx = idx % gw, cz = idx / gw;
			path.add(new Vector3(minX + (cx + 0.5f) * cs, start.y, minZ + (cz + 0.5f) * cs));
		}
		path.add(new Vector3(goal.x, start.y, goal.z));
		moving = true;
		fire("onPathFound", path.size());
	}

	private static int heuristic(int a, int b, int gw) {
		int ax = a % gw, az = a / gw, bx = b % gw, bz = b / gw;
		int dx = Math.abs(ax - bx), dz = Math.abs(az - bz);
		return 10 * (dx + dz) + (14 - 20) * Math.min(dx, dz);
	}

	private static void markBox(boolean[] blocked, int gw, int gd, float minX, float minZ, float cs,
			float x, float z, float hx, float hz) {
		int x0 = Math.max(0, (int) ((x - hx - minX) / cs));
		int x1 = Math.min(gw - 1, (int) ((x + hx - minX) / cs));
		int z0 = Math.max(0, (int) ((z - hz - minZ) / cs));
		int z1 = Math.min(gd - 1, (int) ((z + hz - minZ) / cs));
		for (int cz = z0; cz <= z1; cz++)
			for (int cx = x0; cx <= x1; cx++) blocked[cz * gw + cx] = true;
	}

	private static int nearestFree(boolean[] blocked, int gw, int gd, int gx, int gz) {
		for (int r = 1; r < Math.max(gw, gd); r++) {
			for (int dz = -r; dz <= r; dz++) {
				for (int dx = -r; dx <= r; dx++) {
					int x = gx + dx, z = gz + dz;
					if (x < 0 || z < 0 || x >= gw || z >= gd) continue;
					int i = z * gw + x;
					if (!blocked[i]) return i;
				}
			}
		}
		return -1;
	}

	private void fail() {
		failed = true;
		moving = false;
		path.clear();
		pathIndex = 0;
		fire("onPathFailed");
	}
}
