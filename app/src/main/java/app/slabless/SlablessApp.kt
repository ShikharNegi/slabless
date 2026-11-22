package app.slabless

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point. @HiltAndroidApp generates the root DI container,
 * the Android equivalent of a Spring ApplicationContext.
 */
@HiltAndroidApp
class SlablessApp : Application()
