package com.evati.part1.auth

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidatorTest {

    @Test
    fun `valid email, password, name, and phone pass validation`() {
        assertNull(AuthValidator.validateFullName("Anshul Prajapati"))
        assertNull(AuthValidator.validateEmail("driver@evati.app"))
        assertNull(AuthValidator.validatePhone("+91 98765-43210"))
        assertNull(AuthValidator.validatePassword("safePass123"))
    }

    @Test
    fun `invalid email and short password fail validation`() {
        assertNotNull(AuthValidator.validateEmail("not-an-email"))
        assertNotNull(AuthValidator.validateEmail(""))
        assertNotNull(AuthValidator.validatePassword("123"))
    }

    @Test
    fun `short name and invalid phone fail validation`() {
        assertNotNull(AuthValidator.validateFullName("A"))
        assertNotNull(AuthValidator.validatePhone("12345"))
        assertNotNull(AuthValidator.validatePhone(""))
    }
}
