package com.lumina.engine.runtime.behaviors.lib;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.runtime.Utils.ItemScript;
import com.lumina.engine.runtime.Utils.PlayerItem;
import com.lumina.engine.runtime.Utils.SignalBus;
import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BehaviorInfo;
import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.Param;

/**
 * Listens for a named scene signal and raises the onSignal(PlayerItem source) event. A small optional
 * action can also run at once (click the element, show/hide it, or destroy it) for simple connections.
 */
@BehaviorInfo(name = "Signal Receiver", icon = "link-variant", category = "Signals", targets = BehaviorInfo.Target.BOTH,
		events = {"onSignal(PlayerItem source)"},
		desc = "Listens for a named signal and runs the onSignal event (Godot-style connections).")
public class SignalReceiver extends Behavior {
	public enum Action { NONE, CLICK, SHOW, HIDE, TOGGLE_VISIBLE, DESTROY }

	@Param(label = "Signal", desc = "Name shared with the element that emits it.")
	public String signal = "signal";
	@Param(label = "Then", desc = "Optional action to run when the signal arrives. NONE only raises onSignal.")
	public Action action = Action.NONE;
	@Param(label = "One shot", desc = "Stop listening after the first signal.")
	public boolean oneShot = false;

	private final SignalBus.Listener listener = new SignalBus.Listener() {
		@Override public void onSignal(PlayerItem source) {
			handle(source);
		}
	};
	private boolean listening, handling;

	public void onStart() {
		listen();
	}

	public void onEnable() {
		listen();
	}

	public void onDisable() {
		unlisten();
	}

	public void onDestroy() {
		unlisten();
	}

	private void listen() {
		if (stage == null || listening) return;
		stage.listenSignal(signal, listener);
		listening = true;
	}

	private void unlisten() {
		if (stage == null || !listening) return;
		stage.unlistenSignal(signal, listener);
		listening = false;
	}

	private void handle(PlayerItem source) {
		if (handling) return;
		handling = true;
		try {
			if (oneShot) unlisten();
			fire("onSignal", source);
			applyAction();
		} finally {
			handling = false;
		}
	}

	private void applyAction() {
		if (item == null || action == null || action == Action.NONE) return;
		Actor actor = item.getActor();
		switch (action) {
			case CLICK:
				ItemScript script = item.getScript();
				if (script != null) script.click();
				else if (item.getElementEvents() != null) item.getElementEvents().onClick(item);
				break;
			case SHOW:
				if (actor != null) actor.setVisible(true);
				break;
			case HIDE:
				if (actor != null) actor.setVisible(false);
				break;
			case TOGGLE_VISIBLE:
				if (actor != null) actor.setVisible(!actor.isVisible());
				break;
			case DESTROY:
				item.destroy();
				break;
			default:
				break;
		}
	}

	@Block(label = "set signal name", desc = "Listens to another signal name.", labelAr = "اضبط اسم الإشارة", descAr = "يستمع إلى اسم إشارة آخر.", category = "Signals", args = {"name"})
	public void setSignal(String name) {
		unlisten();
		signal = name == null ? "" : name;
		listen();
	}

	@Block(label = "set signal action", desc = "Sets what runs after onSignal: NONE, CLICK, SHOW, HIDE, TOGGLE_VISIBLE or DESTROY.", labelAr = "اضبط إجراء الإشارة", descAr = "يضبط ما يعمل بعد الإشارة.", category = "Signals", args = {"action"})
	public void setAction(String value) {
		try {
			action = Action.valueOf(value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT));
		} catch (RuntimeException ignored) {
		}
	}

	@Block(label = "listening", desc = "True while this receiver listens to its signal.", labelAr = "يستمع الآن", descAr = "صح أثناء استماعه للإشارة.", category = "Signals")
	public boolean isListening() {
		return listening;
	}
}
