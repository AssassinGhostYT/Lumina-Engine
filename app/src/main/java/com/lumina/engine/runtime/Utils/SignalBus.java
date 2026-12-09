package com.lumina.engine.runtime.Utils;

import com.badlogic.gdx.Gdx;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Scene signal bus (Godot-style signals): elements emit a named signal and any number of
 * listeners on the same scene receive it. Signals live with the running {@link com.lumina.engine.runtime.Items.StageImp},
 * not globally, so opening another scene starts with a clean bus.
 */
public final class SignalBus {
	/** A listener of one signal. */
	public interface Listener {
		void onSignal(PlayerItem source);
	}

	private final HashMap<String, ArrayList<Listener>> listeners = new HashMap<String, ArrayList<Listener>>();
	private int depth;

	public void listen(String signal, Listener listener) {
		String name = clean(signal);
		if (name == null || listener == null) return;
		ArrayList<Listener> list = listeners.get(name);
		if (list == null) {
			list = new ArrayList<Listener>();
			listeners.put(name, list);
		}
		if (!list.contains(listener)) list.add(listener);
	}

	public void unlisten(String signal, Listener listener) {
		String name = clean(signal);
		if (name == null || listener == null) return;
		ArrayList<Listener> list = listeners.get(name);
		if (list == null) return;
		list.remove(listener);
		if (list.isEmpty()) listeners.remove(name);
	}

	public void emit(String signal, PlayerItem source) {
		String name = clean(signal);
		if (name == null || depth >= 32) return;
		ArrayList<Listener> list = listeners.get(name);
		if (list == null || list.isEmpty()) return;
		Listener[] copy = list.toArray(new Listener[0]);
		depth++;
		try {
			for (Listener l : copy) {
				try {
					if (l != null) l.onSignal(source);
				} catch (RuntimeException ex) {
					Gdx.app.error("SignalBus", "Signal " + name + ": " + ex);
				}
			}
		} finally {
			depth--;
		}
	}

	public void clear() {
		listeners.clear();
	}

	public int count(String signal) {
		String name = clean(signal);
		if (name == null) return 0;
		ArrayList<Listener> list = listeners.get(name);
		return list == null ? 0 : list.size();
	}

	private static String clean(String signal) {
		if (signal == null) return null;
		String s = signal.trim();
		return s.length() == 0 ? null : s;
	}
}
