package fishapp.core

import fishapp.core.weight.LengthWeightTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class WeightTest {
    // Made-up coefficients for testing only; real ones come from FishBase.
    private val csv = """
        # test data
        scientific_name,a,b,length_type,source
        Testus fishus,0.01,3.0,TL,unit-test
    """.trimIndent()

    @Test fun parsesAndComputes() {
        val t = LengthWeightTable.parseCsv(csv)
        val p = t["  testus   FISHUS "]!!
        assertEquals(1000.0, p.weightGrams(46.41588833612779), 1e-6) // 0.01 * L^3 = 1000 g
    }

    @Test fun unknownSpeciesIsNull() = assertNull(LengthWeightTable.parseCsv(csv)["Other fish"])

    @Test fun implausibleBIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            LengthWeightTable.parseCsv("scientific_name,a,b,length_type,source\nX y,0.01,5.5,TL,bad")
        }
    }
}
