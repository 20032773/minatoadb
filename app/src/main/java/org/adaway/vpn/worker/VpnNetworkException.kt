package org.adaway.vpn.worker

class VpnNetworkException : Exception {
    constructor(s: String?) : super(s)

    constructor(s: String?, t: Throwable?) : super(s, t)
}
