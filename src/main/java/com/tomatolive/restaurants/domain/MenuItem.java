package com.tomatolive.restaurants.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "menu_items")
public class MenuItem {

  @Id private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "restaurant_id", nullable = false)
  private Restaurant restaurant;

  @Column(nullable = false, length = 200)
  private String name;

  @Column(nullable = false, precision = 12, scale = 2)
  private BigDecimal price;

  @Column(nullable = false)
  private boolean available;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected MenuItem() {}

  public MenuItem(
      UUID id,
      Restaurant restaurant,
      String name,
      BigDecimal price,
      boolean available,
      Instant createdAt) {
    this.id = id;
    this.restaurant = restaurant;
    this.name = name;
    this.price = price;
    this.available = available;
    this.createdAt = createdAt;
  }

  public UUID getId() {
    return id;
  }

  public Restaurant getRestaurant() {
    return restaurant;
  }

  public String getName() {
    return name;
  }

  public BigDecimal getPrice() {
    return price;
  }

  public boolean isAvailable() {
    return available;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
