package com.bellatrixos.wayland

import java.util.concurrent.atomic.AtomicInteger

class ShmResource(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "wl_shm"

    init {
        send(event(0).uint(0)) // argb8888
        send(event(0).uint(1)) // xrgb8888
    }

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        if (opcode == 0) {
            val newId = args.newId()
            val fd = args.fd()
            val size = args.int()
            if (fd < 0) return client.postError(id, INVALID_FD, "create_pool without an fd")
            if (size <= 0) {
                Native.close(fd)
                return client.postError(id, INVALID_STRIDE, "invalid pool size $size")
            }
            val pool = ShmPool(client, newId, fd, size)
            if (pool.ptr == 0L) {
                Native.close(fd)
                return client.postError(id, INVALID_FD, "can't map the pool")
            }
            client.register(pool)
        }
    }

    companion object {
        const val INVALID_FORMAT = 0
        const val INVALID_STRIDE = 1
        const val INVALID_FD = 2
    }
}

class ShmPool(
    client: Client,
    id: Int,
    private val fd: Int,
    size: Int,
) : Resource(client, id, 1) {
    override val iface = "wl_shm_pool"

    @Volatile
    var size = size
        private set

    @Volatile
    var ptr = Native.mmap(fd, size)
        private set

    /** The pool object, its buffers and uploads in progress each hold a reference; the mapping lives while any do. */
    private val refs = AtomicInteger(1)

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> {
                val newId = args.newId()
                val offset = args.int()
                val width = args.int()
                val height = args.int()
                val stride = args.int()
                val format = args.uint()
                if (format != 0 && format != 1) return client.postError(id, ShmResource.INVALID_FORMAT, "unsupported format $format")
                if (width <= 0 || height <= 0 || stride < width.toLong() * 4 || offset < 0 || offset.toLong() + stride.toLong() * height > size) {
                    return client.postError(id, ShmResource.INVALID_STRIDE, "invalid buffer ${width}x$height stride $stride offset $offset")
                }
                ref()
                client.register(ShmBuffer(client, newId, this, offset, width, height, stride, format))
            }
            1 -> destroy()
            2 -> {
                val newSize = args.int()
                // A pool only grows. An upload may be reading the old mapping: it holds a reference, and
                // remapping while it runs would pull the pages from under it, so wait for the copy (it's short).
                if (newSize > size) synchronized(this) {
                    val grown = Native.mmap(fd, newSize)
                    if (grown == 0L) return client.postError(id, ShmResource.INVALID_FD, "can't map the pool")
                    Native.munmap(ptr, size)
                    ptr = grown
                    size = newSize
                }
            }
        }
    }

    override fun onDestroy() = unref()

    fun ref() {
        refs.incrementAndGet()
    }

    fun unref() {
        if (refs.decrementAndGet() == 0) {
            synchronized(this) {
                Native.munmap(ptr, size)
                ptr = 0
            }
            Native.close(fd)
        }
    }
}

class ShmBuffer(
    client: Client,
    id: Int,
    val pool: ShmPool,
    private val offset: Int,
    val width: Int,
    val height: Int,
    private val stride: Int,
    val format: Int,
) : Resource(client, id, 1) {
    override val iface = "wl_buffer"

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        if (opcode == 0) destroy()
    }

    /** Copies [count] rects of [flat] (x, y, w, h each) into [store]. */
    fun copyTo(
        store: PixelStore,
        flat: IntArray,
        count: Int,
    ): Boolean =
        synchronized(pool) {
            // A pool can be resized smaller than a buffer by a buggy client; never read past the mapping.
            if (pool.ptr == 0L || offset + stride.toLong() * height > pool.size) return false
            Native.storeCopy(pool.ptr, offset, stride, format, store.ptr, flat, count) == 0
        }

    /** Hands the buffer back to the client; thread-safe. */
    fun release() {
        if (client.alive) send(event(0))
    }

    override fun onDestroy() = pool.unref()
}
