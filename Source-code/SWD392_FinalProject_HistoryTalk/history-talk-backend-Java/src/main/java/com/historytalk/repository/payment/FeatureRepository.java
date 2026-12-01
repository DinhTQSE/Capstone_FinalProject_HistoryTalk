package com.historytalk.repository.payment;

import com.historytalk.entity.payment.Feature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FeatureRepository extends JpaRepository<Feature, String> {
    List<Feature> findAllByOrderByDisplayOrderAsc();
}
