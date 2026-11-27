package org.donornexa.backend.service;

import org.donornexa.backend.dto.CityResponse;
import org.donornexa.backend.repository.CityRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CityService {
    private final CityRepository cityRepository;

    public CityService(CityRepository cityRepository) {
        this.cityRepository = cityRepository;
    }

    @Transactional(readOnly = true)
    public List<CityResponse> findAll() {
        return cityRepository.findAllByOrderByNameAsc().stream()
                .map(city -> new CityResponse(city.getId(), city.getName(), city.getProvince()))
                .toList();
    }
}
