package com.lumina.engine.runtime.behaviors.lib;

import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BehaviorInfo;
import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.Param;

/**
 * Emits a named scene signal when the element is clicked, starts, is touched, or when a block calls emit().
 * Any SignalReceiver in the same scene listening to the same name reacts to it.
 */
@BehaviorInfo(name = "Signal Emitter", icon = "link-variant", category = "Signals", targets = BehaviorInfo.Target.BOTH,
		desc = "Emits a named signal that other elements can listen to (Godot-style connections).")
public class SignalEmitter extends Behavior {
	public enum Trigger { ON_CLICK, ON_START, ON_TOUCH_START, MANUAL }

	@Param(label = "Signal", desc = "Name shared with the elements that listen to it.")
	public String signal = "signal";
	@Param(label = "When", desc = "What emits the signal automatically. MANUAL only emits when a block or script calls emit().")
	public Trigger trigger = Trigger.ON_CLICK;

	public void onStart() {
		if (trigger == Trigger.ON_START) emit();
	}

	public void onClick() {
		if (trigger == Trigger.ON_CLICK) emit();
	}

	public void onTouchStart(InputEvent event) {
		if (trigger == Trigger.ON_TOUCH_START) emit();
	}

	@Block(label = "emit signal", desc = "Emits the configured signal now.", labelAr = "أطلق الإشارة", descAr = "يُطلق الإشارة المحددة الآن.", category = "Signals")
	public void emit() {
		if (stage != null) stage.emitSignal(signal, item);
	}

	@Block(label = "set signal name", desc = "Changes the signal name.", labelAr = "اضبط اسم الإشارة", descAr = "يغيّر اسم الإشارة.", category = "Signals", args = {"name"})
	public void setSignal(String name) {
		signal = name == null ? "" : name;
	}

	@Block(label = "set signal trigger", desc = "Changes what emits the signal: ON_CLICK, ON_START, ON_TOUCH_START or MANUAL.", labelAr = "اضبط سبب الإشارة", descAr = "يغيّر سبب إطلاق الإشارة.", category = "Signals", args = {"trigger"})
	public void setTrigger(String value) {
		try {
			trigger = Trigger.valueOf(value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT));
		} catch (RuntimeException ignored) {
		}
	}
}
