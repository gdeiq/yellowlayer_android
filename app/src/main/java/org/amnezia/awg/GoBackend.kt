package org.amnezia.awg

object GoBackend {
    init {
        System.loadLibrary("wg-go")
    }

    @JvmStatic external fun awgTurnOn(ifName: String, tunFd: Int, settings: String): Int
    @JvmStatic external fun awgTurnOff(handle: Int)
    @JvmStatic external fun awgGetSocketV4(handle: Int): Int
    @JvmStatic external fun awgGetSocketV6(handle: Int): Int
    @JvmStatic external fun awgGetConfig(handle: Int): String?
    @JvmStatic external fun awgVersion(): String
}
