package app.goke.core.campus

import app.goke.core.erke.ErkePhase
import app.goke.core.repair.RepairConstants
import app.goke.core.repair.RepairFaultType
import app.goke.core.repair.RepairOrder
import app.goke.core.repair.RepairPhase
import app.goke.core.repair.RepairSubmitRequest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ErkeAndRepairContractTest {
    @Test
    fun `unavailable factory provides unsupported erke and repair stubs`() =
        runBlocking {
            val erke = UnavailableCampusAdapterFactory.createErke(Unit, dummyHost())
            assertFalse(erke.isSupported)
            assertTrue(erke.refreshOverview().isFailure)
            assertEquals(ErkePhase.ERROR, erke.state.value.phase)
            erke.clearError()
            assertEquals(ErkePhase.IDLE, erke.state.value.phase)

            val repair = UnavailableCampusAdapterFactory.createRepair(Unit, dummyHost())
            assertFalse(repair.isSupported)
            assertTrue(repair.refreshOrders().isFailure)
            assertEquals(RepairPhase.ERROR, repair.state.value.phase)
            assertTrue(
                repair
                    .submitRepair(
                        RepairSubmitRequest("p002", "b2004", "lbs101", "302", "13800000000", "漏水"),
                    ).isFailure,
            )
            repair.clearError()
            assertEquals(RepairPhase.IDLE, repair.state.value.phase)
        }

    @Test
    fun `repair model derived flags work accurately`() {
        val acFault = RepairFaultType(id = RepairConstants.AC_FAULT_TYPE_ID, name = "学生宿舍空调", largeName = "电器类")
        val tapFault = RepairFaultType(id = "lbs101", name = "水龙头", largeName = "水件类")
        assertTrue(acFault.requiresAcBrand)
        assertFalse(tapFault.requiresAcBrand)

        val activeOrder = RepairOrder(id = 1, statusName = "受理中", cancelTag = "取消", valueTag = "")
        assertTrue(activeOrder.canCancel)
        assertFalse(activeOrder.canRate)
        assertTrue(activeOrder.isActive)

        val doneOrder = RepairOrder(id = 2, statusName = "已完工", cancelTag = "", valueTag = "评价")
        assertFalse(doneOrder.canCancel)
        assertTrue(doneOrder.canRate)
        assertFalse(doneOrder.isActive)

        val cancelledOrder = RepairOrder(id = 3, statusName = "已取消")
        assertFalse(cancelledOrder.isActive)
    }

    private fun dummyHost(): CampusHost =
        java.lang.reflect.Proxy.newProxyInstance(
            CampusHost::class.java.classLoader,
            arrayOf(CampusHost::class.java),
        ) { _, _, _ -> null } as CampusHost
}
