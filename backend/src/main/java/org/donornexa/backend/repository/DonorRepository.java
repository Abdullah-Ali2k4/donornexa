package org.donornexa.backend.repository;

import org.donornexa.backend.entity.Donor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface DonorRepository extends JpaRepository<Donor, Long> {

    @Query("select d from Donor d join fetch d.user join fetch d.city where d.id in :ids")
    List<Donor> findAllWithUserAndCityByIdIn(@Param("ids") Collection<Long> ids);

    boolean existsByCnic(String cnic);

    boolean existsByCnicAndIdNot(String cnic, Long id);
}
