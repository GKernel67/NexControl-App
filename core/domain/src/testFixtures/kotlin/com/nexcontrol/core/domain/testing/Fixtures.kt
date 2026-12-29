package com.nexcontrol.core.domain.testing

import com.nexcontrol.core.model.Capability
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.DeviceEndpoint
import com.nexcontrol.core.model.DeviceId
import com.nexcontrol.core.model.DeviceType
import com.nexcontrol.core.model.IotProviderType
import com.nexcontrol.core.model.RoomId
import com.nexcontrol.core.model.SshConfig
import java.time.Instant

object Fixtures {
    val epoch: Instant = Instant.parse("2026-01-01T00:00:00Z")

    fun connection(
        name: String = "Production",
        config: ConnectionConfig = SshConfig(host = "192.168.1.20", username = "admin"),
        id: ConnectionId = ConnectionId.random(),
    ) = Connection(id = id, name = name, config = config, createdAt = epoch, updatedAt = epoch)

    fun plug(name: String = "TV Plug", roomId: RoomId? = null, id: DeviceId = DeviceId.random()) = Device(
        id = id,
        name = name,
        type = DeviceType.PLUG,
        roomId = roomId,
        provider = IotProviderType.SHELLY_GEN2,
        endpoint = DeviceEndpoint.Http("http://192.168.1.50"),
        capabilities = listOf(Capability.OnOff()),
        createdAt = epoch,
        updatedAt = epoch,
    )
}
