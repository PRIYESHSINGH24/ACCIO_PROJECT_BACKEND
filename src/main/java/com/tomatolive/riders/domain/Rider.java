package com.tomatolive.riders.domain;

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
@Table(name = "riders")
public class Rider {

  @Id private UUID id;

  @OneToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false, unique = true)
  private UserAccount user;

  @Column(name = "display_name", nullable = false, length = 160)
  private String displayName;

  @Column(name = "max_capacity", nullable = false)
  private int maxCapacity;

  @Column(name = "is_active", nullable = false)
  private boolean active;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected Rider() {}

  public Rider(
      UUID id,
      UserAccount user,
      String displayName,
      int maxCapacity,
      boolean active,
      Instant createdAt) {
    this.id = id;
    this.user = user;
    this.displayName = displayName;
    this.maxCapacity = maxCapacity;
    this.active = active;
    this.createdAt = createdAt;
  }

  public UUID getId() {
    return id;
  }

  public UserAccount getUser() {
    return user;
  }

  public String getDisplayName() {
    return displayName;
  }

  public int getMaxCapacity() {
    return maxCapacity;
  }

  public boolean isActive() {
    return active;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
