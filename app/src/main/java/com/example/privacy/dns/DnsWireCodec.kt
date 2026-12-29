package com.example.privacy.dns

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.nio.ByteBuffer

/**
 * Pure Kotlin RFC 1035 DNS wire-format encoder/decoder supporting A (IPv4) and AAAA (IPv6).
 * Bounds-checked with compression-pointer cycle protection against malformed responses.
 */
object DnsWireCodec {
    const val TYPE_A: Int = 1
    const val TYPE_AAAA: Int = 28
    private const val CLASS_IN: Int = 1
    private const val MAX_PACKET_SIZE = 4096
    private const val MAX_COMPRESSION_JUMPS = 16

    data class DecodedDnsResponse(
        val rcode: Int,
        val addresses: List<InetAddress>,
        val minTtlSeconds: Long
    )

    fun encodeQuery(hostname: String, recordType: Int, transactionId: Int = 0): ByteArray {
        val cleanHost = hostname.trim().trimEnd('.')
        require(cleanHost.isNotEmpty() && cleanHost.length <= 253) { "Invalid hostname length" }

        val out = ByteArrayOutputStream(64)
        // Header (12 bytes): ID, Flags (RD=1 -> 0x0100), QDCOUNT=1, AN/NS/AR=0
        out.write((transactionId ushr 8) and 0xFF)
        out.write(transactionId and 0xFF)
        out.write(0x01) // Recursion Desired
        out.write(0x00)
        out.write(0x00); out.write(0x01) // QDCOUNT = 1
        out.write(0x00); out.write(0x00) // ANCOUNT = 0
        out.write(0x00); out.write(0x00) // NSCOUNT = 0
        out.write(0x00); out.write(0x00) // ARCOUNT = 0

        val labels = cleanHost.split('.')
        for (label in labels) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.isNotEmpty() && bytes.size <= 63) { "Invalid DNS label" }
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0x00) // root terminator

        // QTYPE & QCLASS
        out.write((recordType ushr 8) and 0xFF)
        out.write(recordType and 0xFF)
        out.write((CLASS_IN ushr 8) and 0xFF)
        out.write(CLASS_IN and 0xFF)

        return out.toByteArray()
    }

    fun decodeResponse(packet: ByteArray): DecodedDnsResponse {
        if (packet.size < 12 || packet.size > MAX_PACKET_SIZE) {
            throw IllegalArgumentException("Invalid DNS response size: ${packet.size}")
        }
        val flags = readUInt16(packet, 2)
        val rcode = flags and 0x0F
        val qdCount = readUInt16(packet, 4)
        val anCount = readUInt16(packet, 6)

        var offset = 12
        // Skip questions
        repeat(qdCount) {
            offset = skipDomainName(packet, offset)
            if (offset + 4 > packet.size) throw IllegalArgumentException("Truncated DNS question")
            offset += 4
        }

        val addresses = mutableListOf<InetAddress>()
        var minTtl = Long.MAX_VALUE

        repeat(anCount) {
            offset = skipDomainName(packet, offset)
            if (offset + 10 > packet.size) throw IllegalArgumentException("Truncated DNS answer header")
            val type = readUInt16(packet, offset)
            val rrClass = readUInt16(packet, offset + 2)
            val ttl = readUInt32(packet, offset + 4)
            val rdLength = readUInt16(packet, offset + 8)
            offset += 10

            if (offset + rdLength > packet.size) throw IllegalArgumentException("Truncated DNS rdata")

            if (rrClass == CLASS_IN) {
                when {
                    type == TYPE_A && rdLength == 4 -> {
                        val bytes = packet.copyOfRange(offset, offset + 4)
                        addresses.add(InetAddress.getByAddress(bytes))
                        if (ttl > 0) minTtl = minOf(minTtl, ttl)
                    }
                    type == TYPE_AAAA && rdLength == 16 -> {
                        val bytes = packet.copyOfRange(offset, offset + 16)
                        addresses.add(InetAddress.getByAddress(bytes))
                        if (ttl > 0) minTtl = minOf(minTtl, ttl)
                    }
                }
            }
            offset += rdLength
        }

        val safeTtl = if (minTtl == Long.MAX_VALUE) 60L else minTtl.coerceIn(30L, 3600L)
        return DecodedDnsResponse(rcode = rcode, addresses = addresses, minTtlSeconds = safeTtl)
    }

    private fun skipDomainName(packet: ByteArray, startOffset: Int): Int {
        var offset = startOffset
        var jumps = 0
        while (offset < packet.size) {
            val len = packet[offset].toInt() and 0xFF
            when {
                len == 0 -> return offset + 1
                (len and 0xC0) == 0xC0 -> {
                    // Compression pointer (2 bytes) — validate pointer bounds and exit
                    if (offset + 1 >= packet.size) throw IllegalArgumentException("Truncated DNS pointer")
                    jumps++
                    if (jumps > MAX_COMPRESSION_JUMPS) throw IllegalArgumentException("DNS pointer loop")
                    return offset + 2
                }
                (len and 0xC0) != 0 -> throw IllegalArgumentException("Invalid DNS label prefix")
                else -> {
                    offset += 1 + len
                    if (offset > packet.size) throw IllegalArgumentException("DNS label exceeds packet")
                }
            }
        }
        throw IllegalArgumentException("Unterminated DNS domain name")
    }

    private fun readUInt16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readUInt32(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 4).int.toLong() and 0xFFFFFFFFL
}
