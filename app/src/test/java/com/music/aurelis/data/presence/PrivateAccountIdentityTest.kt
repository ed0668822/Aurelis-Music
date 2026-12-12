package com.music.aurelis.data.presence

import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateAccountIdentityTest {
    @Test fun rfc9497P256VoprfVector1() {
        val p = PrivateAccountIdentity
        val blinded = p.blind(byteArrayOf(0), BigInteger("3338fa65ec36e0290022b48eb562889d89dbfa691d1cde91517fa222ed7ad364",16))
        assertEquals("02dd05901038bb31a6fae01828fd8d0e49e35a486b5c5d4b4994013648c01277da", p.hex(blinded.element))
        val pk = p.unhex("03e17e70604bcabe198882c0a1f27a92441e774224ed9c702e51dd17038b102462",33)
        val evaluated = p.unhex("0209f33cab60cf8fe69239b0afbcfcd261af4c1c5632624f2e9ba29b90ae83e4a2",33)
        val proof = p.unhex("e7c2b3c5c954c035949f1f74e6bce2ed539a3be267d1481e9ddb178533df4c2664f69d065c604a4fd953e100b856ad83804eb3845189babfa5a702090d6fc5fa",64)
        assertEquals("0412e8f78b02c415ab3a288e228978376f99927767ff37c5718d420010a645a1", p.hex(p.finish(blinded,pk,evaluated,proof)))
        proof[63] = (proof[63].toInt() xor 1).toByte()
        assertTrue(runCatching { p.finish(blinded,pk,evaluated,proof) }.isFailure)
    }
}
