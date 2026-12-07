package com.craftedbyk.api.shop;

import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<CustomerOrder, Long> {

  /** Loads the items too: the details view reads them after the transaction (open-in-view off). */
  @EntityGraph(attributePaths = "items")
  Optional<CustomerOrder> findByPublicRef(String publicRef);
}
