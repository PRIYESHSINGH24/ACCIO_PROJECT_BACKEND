package com.tomatolive.auth;

import com.tomatolive.infrastructure.config.TomatoProperties;
import com.tomatolive.users.domain.RoleName;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

  private static final int MIN_SECRET_BYTES = 32;
  private static final String CLAIM_ACTOR_ID = "actor_id";
  private static final String CLAIM_ROLE = "role";

  private final SecretKey signingKey;
  private final String issuer;
  private final String audience;
  private final long expirationSeconds;
  private final Clock clock;

  public JwtService(TomatoProperties properties, Clock clock) {
    TomatoProperties.JwtProperties jwt = properties.jwt();
    byte[] secretBytes = jwt.secret().getBytes(StandardCharsets.UTF_8);
    if (secretBytes.length < MIN_SECRET_BYTES) {
      throw new IllegalStateException("JWT secret must be at least 32 bytes for HS256");
    }
    this.signingKey = Keys.hmacShaKeyFor(secretBytes);
    this.issuer = jwt.issuer();
    this.audience = jwt.audience();
    this.expirationSeconds = jwt.expirationSeconds();
    this.clock = clock;
  }

  public String generateToken(UUID userId, UUID actorId, RoleName role) {
    Instant now = Instant.now(clock);
    Instant expiry = now.plusSeconds(expirationSeconds);

    return Jwts.builder()
        .subject(userId.toString())
        .issuer(issuer)
        .audience()
        .add(audience)
        .and()
        .issuedAt(Date.from(now))
        .expiration(Date.from(expiry))
        .claim(CLAIM_ACTOR_ID, actorId.toString())
        .claim(CLAIM_ROLE, role.name())
        .signWith(signingKey, Jwts.SIG.HS256)
        .compact();
  }

  public Optional<AuthenticatedActor> parseAndValidate(String token) {
    try {
      Claims claims =
          Jwts.parser()
              .verifyWith(signingKey)
              .requireIssuer(issuer)
              .requireAudience(audience)
              .clock(() -> Date.from(Instant.now(clock)))
              .build()
              .parseSignedClaims(token)
              .getPayload();

      UUID userId = UUID.fromString(claims.getSubject());
      UUID actorId = UUID.fromString(claims.get(CLAIM_ACTOR_ID, String.class));
      RoleName role = RoleName.valueOf(claims.get(CLAIM_ROLE, String.class));
      return Optional.of(new AuthenticatedActor(userId, actorId, role));
    } catch (JwtException | IllegalArgumentException | NullPointerException ex) {
      return Optional.empty();
    }
  }
}
