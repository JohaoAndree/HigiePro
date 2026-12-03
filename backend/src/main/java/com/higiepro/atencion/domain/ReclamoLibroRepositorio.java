package com.higiepro.atencion.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ReclamoLibroRepositorio extends JpaRepository<ReclamoLibro, Long> {
    Optional<ReclamoLibro> findByCasoId(Long casoId);
}
