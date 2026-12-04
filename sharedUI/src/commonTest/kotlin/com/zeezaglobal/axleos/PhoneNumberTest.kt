package com.zeezaglobal.axleos

import com.zeezaglobal.axleos.data.internationalPhone
import kotlin.test.Test
import kotlin.test.assertEquals

/** Firebase needs the number in international format, the same way the server stores it. */
class PhoneNumberTest {
    @Test
    fun localNumbersGetTheCountryCode() {
        assertEquals("+919847012345", internationalPhone("98470 12345"))
        assertEquals("+919847012345", internationalPhone("09847012345"))
        assertEquals("+919847012345", internationalPhone("+91 98470-12345"))
        assertEquals("+919847012345", internationalPhone("00919847012345"))
        assertEquals("+919847012345", internationalPhone("919847012345"))
    }
}
