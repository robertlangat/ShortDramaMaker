package com.shortdramamaker.ai.core.network

import com.shortdramamaker.ai.core.common.AppError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ErrorMapperTest {
    @Test fun insufficientCredits() {
        val e = ErrorMapper.fromHttp(402, """{"detail":{"error":"insufficient_credits","needed":12,"balance":3}}""")
        assertEquals(AppError.InsufficientCredits(12, 3), e)
    }

    @Test fun contentPolicy() {
        val e = ErrorMapper.fromHttp(422, """{"detail":{"error":"content_policy","categories":["impersonation"]}}""")
        assertEquals(listOf("impersonation"), (e as AppError.ContentPolicy).categories)
    }

    @Test fun offline() = assertTrue(ErrorMapper.map(IOException()) is AppError.Offline)

    @Test fun plainValidationDetail() {
        val e = ErrorMapper.fromHttp(409, """{"detail":"generate a script first"}""")
        assertEquals("generate a script first", (e as AppError.Validation).message)
    }
}
