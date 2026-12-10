package com.kmworks.kmreader.core.local.reconcile

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LocalReconcileModule {

    @Binds
    @Singleton
    abstract fun bindLocalCatalogStore(implementation: RoomLocalCatalogStore): LocalCatalogStore

    @Binds
    @Singleton
    abstract fun bindLocalOriginalStore(implementation: StorageLocalOriginalStore): LocalOriginalStore
}
