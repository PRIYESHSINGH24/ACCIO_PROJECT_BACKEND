package com.tomatolive.users.repository;

import com.tomatolive.users.domain.Role;
import com.tomatolive.users.domain.RoleName;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleRepository extends JpaRepository<Role, Short> {
  Optional<Role> findByName(RoleName name);
}
