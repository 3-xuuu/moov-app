package com.moovpark.moovapp.center.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface CenterRepository extends JpaRepository<Center, UUID> {

    Optional<Center> findByKind(String kind);
}
