package com.inventiq.infrastructure.persistence.jpa;

import com.inventiq.infrastructure.persistence.entity.BatchEntity;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data genera la consulta SQL a partir del nombre de cada método. */
public interface BatchJpaRepository extends JpaRepository<BatchEntity, Long> {

    /** Lotes de un producto con más de 'quantity' unidades restantes. */
    List<BatchEntity> findByProductIdAndQuantityRemainingGreaterThan(Long productId, int quantity);

    /** Lotes con unidades que vencen antes de 'limit'. */
    List<BatchEntity> findByExpirationDateBeforeAndQuantityRemainingGreaterThan(LocalDate limit, int quantity);

    /** Stock vendible agrupado por producto (con unidades y sin vencer): [id del producto, unidades]. */
    @Query("select b.productId, sum(b.quantityRemaining) from BatchEntity b where b.quantityRemaining > 0 "
            + "and (b.expirationDate is null or b.expirationDate >= :today) group by b.productId")
    List<Object[]> sumAvailableByProduct(@Param("today") LocalDate today);
}
