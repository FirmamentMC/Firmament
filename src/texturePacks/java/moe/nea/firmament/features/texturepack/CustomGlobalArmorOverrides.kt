@file:UseSerializers(IdentifierSerializer::class)

package moe.nea.firmament.features.texturepack

import java.util.Optional
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.UseSerializers
import net.minecraft.client.resources.model.EquipmentClientInfo
import net.minecraft.core.Holder
import net.minecraft.world.item.equipment.Equippable
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.equipment.EquipmentAssets
import net.minecraft.resources.ResourceKey
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimplePreparableReloadListener
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.profiling.ProfilerFiller
import moe.nea.firmament.Firmament
import moe.nea.firmament.annotations.Subscribe
import moe.nea.firmament.events.FinalizeResourceManagerEvent
import moe.nea.firmament.features.texturepack.CustomGlobalTextures.logger
import moe.nea.firmament.util.IdentifierSerializer
import moe.nea.firmament.util.collections.WeakCache
import moe.nea.firmament.util.intoOptional
import moe.nea.firmament.util.mc.accessor
import moe.nea.firmament.util.skyBlockId

object CustomGlobalArmorOverrides {
	@Serializable
	data class ArmorOverride(
        @SerialName("item_ids")
		val itemIds: List<String>,
        val layers: List<ArmorOverrideLayer>? = null,
        val model: Identifier? = null,
        val overrides: List<ArmorOverrideOverride> = listOf(),
	) {
		@Transient
		lateinit var modelIdentifier: Identifier
		fun bake(manager: ResourceManager) {
			modelIdentifier = bakeModel(model, layers)
			overrides.forEach { it.bake(manager) }
		}

		init {
			require(layers != null || model != null) { "Either model or layers must be specified for armor override" }
			require(layers == null || model == null) { "Can't specify both model and layers for armor override" }
		}
	}

	@Serializable
	data class ArmorOverrideLayer(
        val tint: Boolean = false,
        val identifier: Identifier,
        val suffix: String = "",
	)

	@Serializable
	data class ArmorOverrideOverride(
        val predicate: FirmamentModelPredicate,
        val layers: List<ArmorOverrideLayer>? = null,
        val model: Identifier? = null,
	) {
		init {
			require(layers != null || model != null) { "Either model or layers must be specified for armor override override" }
			require(layers == null || model == null) { "Can't specify both model and layers for armor override override" }
		}

		@Transient
		lateinit var modelIdentifier: Identifier
		fun bake(manager: ResourceManager) {
			modelIdentifier = bakeModel(model, layers)
		}
	}


	private fun resolveComponent(slot: EquipmentSlot, model: Identifier): Equippable {
		return Equippable(
			slot,
			SoundEvents.ARMOR_EQUIP_GENERIC,
			Optional.of(ResourceKey.create(EquipmentAssets.ROOT_ID, model)),
			Optional.empty(),
			Optional.empty(),
			false,
			false,
			false,
			false,
			false,
			SoundEvents.ARMOR_EQUIP_GENERIC
		)
	}

	// TODO: BipedEntityRenderer.getEquippedStack create copies of itemstacks for rendering. This means this cache is essentially useless
	// If i figure out how to circumvent this (maybe track the origin of those copied itemstacks in some sort of variable in the itemstack to track back the original instance) i should reenable this cache.
	// Then also re add this to the cache clearing function
	val overrideCache =
		WeakCache.dontMemoize<ItemStack, EquipmentSlot, Optional<Equippable>>("ArmorOverrides") { stack, slot ->
			val id = stack.accessor().skyBlockId ?: return@dontMemoize Optional.empty()
			val override = overrides[id.neuItem] ?: return@dontMemoize Optional.empty()
			for (suboverride in override.overrides) {
				if (suboverride.predicate.test(stack)) {
					return@dontMemoize resolveComponent(slot, suboverride.modelIdentifier).intoOptional()
				}
			}
			return@dontMemoize resolveComponent(slot, override.modelIdentifier).intoOptional()
		}

	var overrides: Map<String, ArmorOverride> = mapOf()
	private var bakedOverrides: MutableMap<Identifier, EquipmentClientInfo> = mutableMapOf()
	private val sentinelFirmRunning = AtomicInteger()

	private fun bakeModel(model: Identifier?, layers: List<ArmorOverrideLayer>?): Identifier {
		require(model == null || layers == null)
		if (model != null) {
			return model
		} else if (layers != null) {
			val idNumber = sentinelFirmRunning.incrementAndGet()
			val identifier = Identifier.parse("firmament:sentinel/armor/$idNumber")
			val equipmentLayers = layers.map {
				EquipmentClientInfo.Layer(
					it.identifier, if (it.tint) {
						Optional.of(EquipmentClientInfo.Dyeable(Optional.of(0xFFA06540.toInt())))
					} else {
						Optional.empty()
					},
					false
				)
			}
			bakedOverrides[identifier] = EquipmentClientInfo(
				mapOf(
					EquipmentClientInfo.LayerType.HUMANOID to equipmentLayers,
					EquipmentClientInfo.LayerType.HUMANOID_LEGGINGS to equipmentLayers,
				),
				emptyList()
			)
			return identifier
		} else {
			error("Either model or layers must be non null")
		}
	}


	@Subscribe
	fun onStart(event: FinalizeResourceManagerEvent) {
		event.resourceManager.registerReloadListener(object :
			                                       SimplePreparableReloadListener<Map<String, ArmorOverride>>() {
			override fun prepare(manager: ResourceManager, profiler: ProfilerFiller): Map<String, ArmorOverride> {
				val overrideFiles = manager.listResources("overrides/armor_models") {
					it.namespace == "firmskyblock" && it.path.endsWith(".json")
				}
				val overrides = overrideFiles.mapNotNull {
					Firmament.tryDecodeJsonFromStream<ArmorOverride>(it.value.open()).getOrElse { ex ->
						logger.error("Failed to load armor texture override at ${it.key}", ex)
						null
					}
				}
				bakedOverrides.clear()
				val associatedMap = overrides.flatMap { obj -> obj.itemIds.map { it to obj } }
					.toMap()
				associatedMap.forEach { it.value.bake(manager) }
				return associatedMap
			}

			override fun apply(prepared: Map<String, ArmorOverride>, manager: ResourceManager, profiler: ProfilerFiller) {
				overrides = prepared
			}
		})
	}

	@JvmStatic
	fun overrideArmor(itemStack: ItemStack, slot: EquipmentSlot): Optional<Equippable> {
		if (!CustomSkyBlockTextures.TConfig.enableArmorOverrides) return Optional.empty()
		return overrideCache.invoke(itemStack, slot)
	}

	@JvmStatic
	fun overrideArmorLayer(id: Identifier): EquipmentClientInfo? {
		if (!CustomSkyBlockTextures.TConfig.enableArmorOverrides) return null
		return bakedOverrides[id]
	}

}
