package app.slabless.di

import app.slabless.theme.AllThemesUnlocked
import app.slabless.theme.AssetThemeCatalogSource
import app.slabless.theme.ThemeCatalogSource
import app.slabless.theme.ThemeEntitlements
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Interface → implementation bindings (like choosing a @Primary bean in Spring). */
@Module
@InstallIn(SingletonComponent::class)
abstract class ThemeModule {
    @Binds
    abstract fun bindCatalogSource(impl: AssetThemeCatalogSource): ThemeCatalogSource

    /** Swap this binding for a purchase-backed implementation if fun themes become an unlock. */
    @Binds
    abstract fun bindEntitlements(impl: AllThemesUnlocked): ThemeEntitlements
}
