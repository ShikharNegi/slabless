package app.slabless.ui.navigation

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Done / Close on the analysing screen, with the app's real routes and tab switching. */
@RunWith(AndroidJUnit4::class)
class LeaveAnalysisTest {
    @get:Rule val compose = createComposeRule()

    private fun host(): NavHostController {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = HomeRoute) {
                composable<HomeRoute> {}
                composable<GradesRoute> {}
                composable<PreGradeFlowRoute> {}
                composable<PreGradeAnalysingRoute> {}
            }
        }
        compose.waitForIdle()
        return nav
    }

    private fun NavHostController.isOn(route: kotlin.reflect.KClass<*>) = currentDestination!!.hasRoute(route)

    private fun startedFrom(nav: NavHostController) {
        // as the shell does: the recording flow is replaced by the analysing screen
        compose.runOnUiThread {
            nav.navigate(PreGradeFlowRoute())
            nav.navigate(PreGradeAnalysingRoute(1)) { popUpTo<PreGradeFlowRoute> { inclusive = true } }
        }
        compose.waitForIdle()
    }

    @Test
    fun `started from the Grades tab, Done goes to Grades (it used to stay on the analysing screen)`() {
        val nav = host()
        compose.runOnUiThread { nav.navigateTopLevel(TopLevelDestination.GRADES) }
        startedFrom(nav)
        compose.runOnUiThread { nav.leaveAnalysis() }
        compose.waitForIdle()
        assertThat(nav.isOn(GradesRoute::class)).isTrue()
        // and Back from there doesn't bring the analysing screen back
        compose.runOnUiThread { nav.popBackStack() }
        compose.waitForIdle()
        assertThat(nav.isOn(PreGradeAnalysingRoute::class)).isFalse()
    }

    @Test
    fun `started from Home, Done goes to Grades`() {
        val nav = host()
        startedFrom(nav)
        compose.runOnUiThread { nav.leaveAnalysis() }
        compose.waitForIdle()
        assertThat(nav.isOn(GradesRoute::class)).isTrue()
    }

    @Test
    fun `opened from a notification over Grades, Done goes to Grades`() {
        val nav = host()
        compose.runOnUiThread {
            nav.navigateTopLevel(TopLevelDestination.GRADES)
            nav.navigate(PreGradeAnalysingRoute(1)) { launchSingleTop = true }
        }
        compose.waitForIdle()
        compose.runOnUiThread { nav.leaveAnalysis() }
        compose.waitForIdle()
        assertThat(nav.isOn(GradesRoute::class)).isTrue()
    }
}
