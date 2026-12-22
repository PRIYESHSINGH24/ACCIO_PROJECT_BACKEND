package com.tomatolive.auth;

import com.tomatolive.users.domain.RoleName;
import java.util.UUID;

public record AuthenticatedActor(UUID userId, UUID actorId, RoleName role) {}
