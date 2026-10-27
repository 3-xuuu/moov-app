package com.moovpark.moovapp.center.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface CenterRepository extends JpaRepository<Center, UUID> {
}
