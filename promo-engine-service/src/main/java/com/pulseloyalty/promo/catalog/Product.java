package com.pulseloyalty.promo.catalog;

import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Catalog entry.
 *
 * @param attributes category-specific details, such as roast for coffee or size for apparel
 */
@Document("products")
public record Product(
    @Id String sku,
    String name,
    @Indexed String category,
    String brand,
    Map<String, Object> attributes) {}
