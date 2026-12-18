package moe.nea.firmament.util.mc

import com.mojang.serialization.DynamicOps
import net.minecraft.core.HolderLookup
import net.minecraft.resources.RegistryOps

class TolerantRegistriesOps<T : Any>(
	delegate: DynamicOps<T>,
	registryInfoGetter: RegistryOps.RegistryInfoLookup
) : RegistryOps<T>(delegate, registryInfoGetter) {
	constructor(delegate: DynamicOps<T>, registry: HolderLookup.Provider) :
		this(delegate, HolderLookupAdapter(registry))
}