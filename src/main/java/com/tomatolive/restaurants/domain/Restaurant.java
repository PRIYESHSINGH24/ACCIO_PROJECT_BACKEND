package com.tomatolive.restaurants.domain;

import com.tomatolive.users.domain.UserAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "restaurants")
public class Restaurant {

  @Id private UUID id;

  @OneToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false, unique = true)
  private UserAccount user;

  @Column(nullable = false, length = 200)
  private String name;

  @Column(nullable = false)
  private double lat;

  @Column(nullable = false)
  private double lng;

  @Column(name = "is_open", nullable = false)
  private boolean open;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected Restaurant() {}

  public Restaurant(
      UUID id,
      UserAccount user,
      String name,
      double lat,
      double lng,
      boolean open,
      Instant createdAt) {
    this.id = id;
    this.user = user;
    this.name = name;
    this.lat = lat;
    this.lng = lng;
    this.open = open;
    this.createdAt = createdAt;
  }

  public UUID getId() {
    return id;
  }

  public UserAccount getUser() {
    return user;
  }

  public String getName() {
    return name;
  }

  public double getLat() {
    return lat;
  }

  public double getLng() {
    return lng;
  }

  public boolean isOpen() {
    return open;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
