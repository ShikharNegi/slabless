package app.slabless.di

import app.slabless.data.grading.CloseUpVideos
import app.slabless.data.grading.CollectedCloseUps
import app.slabless.data.grading.PreGradeAnalyzer
import app.slabless.data.grading.SideVideoAnalyzer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class GradingModule {
    @Binds
    abstract fun bindSideAnalyzer(impl: PreGradeAnalyzer): SideVideoAnalyzer

    @Binds
    abstract fun bindCloseUps(impl: CollectedCloseUps): CloseUpVideos
}
