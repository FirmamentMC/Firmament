package moe.nea.firmament.keybindings

import org.lwjgl.sdl.SDLKeyboard
import org.lwjgl.sdl.SDLKeycode
import org.lwjgl.sdl.SDLMouse
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.put
import net.minecraft.client.Minecraft
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonInfo
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.platform.MacosUtil
import net.minecraft.network.chat.Component
import moe.nea.firmament.util.MC
import moe.nea.firmament.util.mc.InitLevel

@Serializable(with = GenericInputButton.Serializer::class)
sealed interface GenericInputButton {

	object Serializer : KSerializer<GenericInputButton> {
		override val descriptor: SerialDescriptor
			get() = SerialDescriptor("Firmament:GenericInputButton", JsonElement.serializer().descriptor)

		override fun serialize(
			encoder: Encoder,
			value: GenericInputButton
		) {
			JsonElement.serializer().serialize(
				encoder,
				when (value) {
					is KeyCodeButton -> buildJsonObject { put("keyCode", value.keyCode) }
					is MouseButton -> buildJsonObject { put("mouse", value.mouseButton) }
					is ScanCodeButton -> buildJsonObject { put("scanCode", value.scanCode) }
					Unbound -> JsonNull
				})
		}

		override fun deserialize(decoder: Decoder): GenericInputButton {
			val element = JsonElement.serializer().deserialize(decoder)
			if (element is JsonNull)
				return Unbound
			require(element is JsonObject)
			(element["keyCode"] as? JsonPrimitive)?.let {
				return KeyCodeButton(it.int)
			}
			(element["mouse"] as? JsonPrimitive)?.let {
				return MouseButton(it.int)
			}
			(element["scanCode"] as? JsonPrimitive)?.let {
				return ScanCodeButton(it.int)
			}
			error("Could not parse GenericInputButton: $element")
		}
	}

	companion object {

		fun of(event: KeyEvent) = ofKeyAndScan(event.input(), event.key)
		fun escape() = ofKeyCode(SDLKeycode.SDLK_ESCAPE)
		fun ofKeyCode(keyCode: Int): GenericInputButton = KeyCodeButton(keyCode)
		fun ofScanCode(scanCode: Int): GenericInputButton = ScanCodeButton(scanCode)
		fun ofScanCodeFromKeyCode(keyCode: Int): GenericInputButton =
			ScanCodeButton(SDLKeyboard.SDL_GetScancodeFromKey(keyCode, null))
		fun unbound(): GenericInputButton = Unbound
		fun mouse(mouseButton: Int): GenericInputButton = MouseButton(mouseButton)
		fun ofKeyAndScan(keyCode: Int, scanCode: Int): GenericInputButton {
			if (keyCode == SDLKeycode.SDLK_UNKNOWN)
				return ofScanCode(scanCode)
			return ofKeyCode(keyCode)
		}
	}

	data object Unbound : GenericInputButton {
		override fun toInputKey(): InputConstants.Key {
			return InputConstants.UNKNOWN
		}

		override fun isBound(): Boolean {
			return false
		}

		override fun isPressed(): Boolean {
			return false
		}
	}

	data class MouseButton(
		val mouseButton: Int
	) : GenericInputButton {
		override fun toInputKey(): InputConstants.Key {
			return InputConstants.Type.MOUSE.getOrCreate(mouseButton)
		}

		override fun isPressed(): Boolean {
			return SDLMouse.SDL_GetMouseState(null, null) and (1 shl (mouseButton - 1)) != 0
		}
	}

	data class KeyCodeButton(
		val keyCode: Int
	) : GenericInputButton {
		override fun toInputKey(): InputConstants.Key {
			return InputConstants.Type.KEYBOARD.getOrCreate(
				SDLKeyboard.SDL_GetScancodeFromKey(keyCode, null)
			)
		}

		override fun isPressed(): Boolean {
			return InputConstants.isKeyDown(
				SDLKeyboard.SDL_GetScancodeFromKey(keyCode, null)
			)
		}

		override fun isCtrl(): Boolean {
			return keyCode in InputModifiers.controlKeys
		}

		override fun isAlt(): Boolean {
			return keyCode in InputModifiers.altKeys
		}

		override fun isShift(): Boolean {
			return keyCode in InputModifiers.shiftKeys
		}

		override fun isSuper(): Boolean {
			return keyCode in InputModifiers.superKeys
		}
	}

	data class ScanCodeButton(
		val scanCode: Int
	) : GenericInputButton {
		override fun toInputKey(): InputConstants.Key {
			return InputConstants.Type.KEYBOARD.getOrCreate(scanCode)
		}

		override fun isPressed(): Boolean {
			return FirmamentKeyboardState.isScancodeDown(scanCode)
		}
	}

	fun isBound() = true

	fun isModifier() = isCtrl() || isAlt() || isSuper() || isShift()
	fun isCtrl() = false
	fun isAlt() = false
	fun isSuper() = false
	fun isShift() = false

	fun toInputKey(): InputConstants.Key
	fun format(): Component =
		if (InitLevel.isAtLeast(InitLevel.RENDER_INIT)) {
			toInputKey().displayName
		} else {
			Component.nullToEmpty(toString())
		}

	fun matches(inputAction: GenericInputAction) = inputAction.matches(this)
	fun isPressed(): Boolean
}

sealed interface GenericInputAction {
	fun matches(inputButton: GenericInputButton): Boolean

	data class MouseInput(
		val mouseButton: Int
	) : GenericInputAction {
		override fun matches(inputButton: GenericInputButton): Boolean {
			return inputButton is GenericInputButton.MouseButton && inputButton.mouseButton == mouseButton
		}
	}

	data class KeyboardInput(
		val keyCode: Int,
		val scanCode: Int,
	) : GenericInputAction {
		override fun matches(inputButton: GenericInputButton): Boolean {
			return when (inputButton) {
				is GenericInputButton.KeyCodeButton -> inputButton.keyCode == keyCode
				is GenericInputButton.ScanCodeButton -> inputButton.scanCode == scanCode
				else -> false
			}
		}
	}

	companion object {
		@JvmStatic
		fun mouse(mouseButton: Int): GenericInputAction = MouseInput(mouseButton)

		@JvmStatic
		fun mouse(click: MouseButtonEvent): GenericInputAction = mouse(click.button())

		@JvmStatic
		fun of(input: net.minecraft.client.input.MouseButtonInfo): GenericInputAction = mouse(input.button)
		@JvmStatic
		fun of(input: KeyEvent): GenericInputAction = key(input.input(), input.key)

		@JvmStatic
		fun key(keyCode: Int, scanCode: Int): GenericInputAction = KeyboardInput(keyCode, scanCode)
	}
}

@Serializable
data class InputModifiers(
    val modifiers: Int
) {
    companion object {
        @JvmStatic
        fun current(): InputModifiers {
            val state = SDLKeyboard.SDL_GetModState().toInt()

            val ctrl = if (MacosUtil.IS_MACOS) {
                state and SDLKeycode.SDL_KMOD_GUI != 0
            } else {
                state and SDLKeycode.SDL_KMOD_CTRL != 0
            }
            val shift = state and SDLKeycode.SDL_KMOD_SHIFT != 0
            val alt = state and SDLKeycode.SDL_KMOD_ALT != 0
            val `super` = state and SDLKeycode.SDL_KMOD_GUI != 0

            return of(
                ctrl = ctrl,
                shift = shift,
                alt = alt,
                `super` = `super`,
            )
        }

        val superKeys = listOf(
            SDLKeycode.SDLK_LGUI,
            SDLKeycode.SDLK_RGUI
        )

        val controlKeys = if (MacosUtil.IS_MACOS) {
            superKeys
        } else {
            listOf(SDLKeycode.SDLK_LCTRL, SDLKeycode.SDLK_RCTRL)
        }

        val shiftKeys = listOf(
            SDLKeycode.SDLK_LSHIFT,
            SDLKeycode.SDLK_RSHIFT
        )

        val altKeys = listOf(
            SDLKeycode.SDLK_LALT,
            SDLKeycode.SDLK_RALT
        )

        fun of(
            vararg useNamedArgs: Boolean,
            ctrl: Boolean = false,
            shift: Boolean = false,
            alt: Boolean = false,
            `super`: Boolean = false
        ): InputModifiers {
            require(useNamedArgs.isEmpty())
            return InputModifiers(
                (if (ctrl) SDLKeycode.SDL_KMOD_CTRL else 0)
                    or (if (shift) SDLKeycode.SDL_KMOD_SHIFT else 0)
                    or (if (alt) SDLKeycode.SDL_KMOD_ALT else 0)
                    or (if (`super`) SDLKeycode.SDL_KMOD_GUI else 0)
            )
        }

        fun ofKeyCodes(vararg keys: Int): InputModifiers {
            var mods = 0
            for (key in keys) {
                if (key in superKeys)
                    mods = mods or SDLKeycode.SDL_KMOD_GUI
                if (key in controlKeys)
                    mods = mods or SDLKeycode.SDL_KMOD_CTRL
                if (key in altKeys)
                    mods = mods or SDLKeycode.SDL_KMOD_ALT
                if (key in shiftKeys)
                    mods = mods or SDLKeycode.SDL_KMOD_SHIFT
            }
            return of(mods)
        }

        @JvmStatic
        fun of(modifiers: Int) = InputModifiers(modifiers)

        @JvmStatic
        fun of(input: InputWithModifiers) = InputModifiers(input.modifiers())

        fun none(): InputModifiers {
            return InputModifiers(0)
        }

        fun ofKey(button: GenericInputButton): InputModifiers {
            return when (button) {
                is GenericInputButton.KeyCodeButton -> ofKeyCodes(button.keyCode)
                else -> none()
            }
        }
    }

    fun isAtLeast(other: InputModifiers): Boolean {
        return this.modifiers and other.modifiers == this.modifiers
    }

    fun without(other: InputModifiers): InputModifiers {
        return InputModifiers(this.modifiers and other.modifiers.inv())
    }

    fun isEmpty() = modifiers == 0

    fun getFlag(flag: Int) = modifiers and flag != 0

    val ctrl get() = getFlag(SDLKeycode.SDL_KMOD_CTRL)
    val shift get() = getFlag(SDLKeycode.SDL_KMOD_SHIFT)
    val alt get() = getFlag(SDLKeycode.SDL_KMOD_ALT)
    val `super` get() = getFlag(SDLKeycode.SDL_KMOD_GUI)

    override fun toString(): String {
        return listOfNotNull(
            if (ctrl) "CTRL" else null,
            if (shift) "SHIFT" else null,
            if (alt) "ALT" else null,
            if (`super`) "SUPER" else null,
        ).joinToString(" + ")
    }

    fun matches(other: InputModifiers, atLeast: Boolean): Boolean {
        if (atLeast)
            return isAtLeast(other)
        return this == other
    }

    fun format(): Component {
        return Component.nullToEmpty(toString())
    }
}
