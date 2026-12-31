package com.bellatrixos.wayland

class SubcompositorResource(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "wl_subcompositor"

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> {
                val newId = args.newId()
                val surface = client.get<Surface>(args.obj()) ?: return
                val parent = client.get<Surface>(args.obj()) ?: return
                // A loop of subsurfaces would recurse forever when the window draws.
                if (surface === parent || surface.isAncestorOf(parent)) return client.postError(id, 0, "subsurface would be its own ancestor")
                client.register(Subsurface(client, newId, surface, parent))
            }
        }
    }

    private fun Surface.isAncestorOf(other: Surface): Boolean = children.any { it.surface === other || it.surface.isAncestorOf(other) }
}

/** Subsurfaces are treated as desynchronized: their commits apply immediately. */
class Subsurface(
    client: Client,
    id: Int,
    val surface: Surface,
    parent: Surface,
) : Resource(client, id, 1),
    SurfaceRole {
    override val iface = "wl_subsurface"

    /** Null once the parent is gone; the subsurface is then hidden. */
    var parent: Surface? = parent
        private set

    var x = 0
        private set
    var y = 0
        private set
    var below = false
        private set
    private var pendingX = 0
    private var pendingY = 0

    init {
        surface.role = this
        parent.children += this
    }

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> {
                pendingX = args.int()
                pendingY = args.int()
            }
            2 -> below = false // place_above
            3 -> below = true // place_below
            4, 5 -> Unit // set_sync / set_desync
        }
    }

    override fun onCommit() = Unit

    /** Position is double-buffered state of the parent surface. */
    fun applyPosition() {
        x = pendingX
        y = pendingY
    }

    fun parentDestroyed() {
        parent?.children?.remove(this)
        parent = null
    }

    override fun onDestroy() {
        // Looked up before detaching: afterwards the surface no longer leads to its window.
        val renderer = parent?.let { client.server.toplevelOf(it) }?.renderer
        parent?.children?.remove(this)
        if (surface.role === this) surface.role = null
        renderer?.requestFrame()
    }
}
