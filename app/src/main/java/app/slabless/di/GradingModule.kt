package app.slabless.di

import app.slabless.data.grading.AndroidPhotoLoader
import app.slabless.data.grading.CardTextReader
import app.slabless.data.grading.PhotoLoader
import app.slabless.data.grading.CloseUpVideos
import app.slabless.data.grading.MlKitCardTextReader
import app.slabless.data.grading.CloseUpAnalyzer
import app.slabless.data.grading.PreGradeAnalysisQueue
import app.slabless.data.grading.PreGradeAnalyzer
import app.slabless.data.grading.PreGradeLinkScheduler
import app.slabless.data.grading.WorkManagerPreGradeAnalysisQueue
import app.slabless.data.grading.WorkManagerPreGradeLinkScheduler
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
    abstract fun bindPhotoLoader(impl: AndroidPhotoLoader): PhotoLoader

    @Binds
    abstract fun bindCloseUps(impl: CloseUpAnalyzer): CloseUpVideos

    @Binds
    abstract fun bindAnalysisQueue(impl: WorkManagerPreGradeAnalysisQueue): PreGradeAnalysisQueue

    @Binds
    abstract fun bindLinkScheduler(impl: WorkManagerPreGradeLinkScheduler): PreGradeLinkScheduler

    @Binds
    abstract fun bindTextReader(impl: MlKitCardTextReader): CardTextReader
}
