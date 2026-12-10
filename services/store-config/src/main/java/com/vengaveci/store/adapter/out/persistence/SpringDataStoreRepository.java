package com.vengaveci.store.adapter.out.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataStoreRepository extends JpaRepository<StoreEntity, UUID> {
}
