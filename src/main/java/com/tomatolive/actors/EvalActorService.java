package com.tomatolive.actors;

import com.tomatolive.actors.EvalActorDtos.ActorToken;
import com.tomatolive.actors.EvalActorDtos.EvalActorsRequest;
import com.tomatolive.actors.EvalActorDtos.EvalActorsResponse;
import com.tomatolive.actors.EvalActorDtos.RiderActor;
import com.tomatolive.auth.JwtService;
import com.tomatolive.restaurants.domain.MenuItem;
import com.tomatolive.restaurants.domain.Restaurant;
import com.tomatolive.restaurants.repository.MenuItemRepository;
import com.tomatolive.restaurants.repository.RestaurantRepository;
import com.tomatolive.riders.domain.Rider;
import com.tomatolive.riders.repository.RiderRepository;
import com.tomatolive.users.domain.Customer;
import com.tomatolive.users.domain.Role;
import com.tomatolive.users.domain.RoleName;
import com.tomatolive.users.domain.UserAccount;
import com.tomatolive.users.repository.CustomerRepository;
import com.tomatolive.users.repository.RoleRepository;
import com.tomatolive.users.repository.UserAccountRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "tomato.eval.enable-actors", havingValue = "true")
public class EvalActorService {

  private final RoleRepository roleRepository;
  private final UserAccountRepository userAccountRepository;
  private final CustomerRepository customerRepository;
  private final RestaurantRepository restaurantRepository;
  private final MenuItemRepository menuItemRepository;
  private final RiderRepository riderRepository;
  private final JwtService jwtService;
  private final Clock clock;

  public EvalActorService(
      RoleRepository roleRepository,
      UserAccountRepository userAccountRepository,
      CustomerRepository customerRepository,
      RestaurantRepository restaurantRepository,
      MenuItemRepository menuItemRepository,
      RiderRepository riderRepository,
      JwtService jwtService,
      Clock clock) {
    this.roleRepository = roleRepository;
    this.userAccountRepository = userAccountRepository;
    this.customerRepository = customerRepository;
    this.restaurantRepository = restaurantRepository;
    this.menuItemRepository = menuItemRepository;
    this.riderRepository = riderRepository;
    this.jwtService = jwtService;
    this.clock = clock;
  }

  @Transactional
  public EvalActorsResponse createActors(EvalActorsRequest request) {
    Instant now = Instant.now(clock);
    int capacity = request.effectiveCapacity();

    Role riderRole = role(RoleName.RIDER);
    Role restaurantRole = role(RoleName.RESTAURANT);
    Role customerRole = role(RoleName.CUSTOMER);

    List<RiderActor> riders = new ArrayList<>();
    for (int i = 0; i < request.riders(); i++) {
      UUID userId = UUID.randomUUID();
      UUID riderId = UUID.randomUUID();
      UserAccount user =
          userAccountRepository.save(
              new UserAccount(
                  userId, "eval-rider-" + riderId + "@tomato.local", null, riderRole, true, now));
      riderRepository.save(new Rider(riderId, user, "Eval Rider " + (i + 1), capacity, true, now));
      String token = jwtService.generateToken(userId, riderId, RoleName.RIDER);
      riders.add(new RiderActor(riderId.toString(), token, capacity));
    }

    List<ActorToken> restaurants = new ArrayList<>();
    for (int i = 0; i < request.restaurants(); i++) {
      UUID userId = UUID.randomUUID();
      UUID restaurantId = UUID.randomUUID();
      UserAccount user =
          userAccountRepository.save(
              new UserAccount(
                  userId,
                  "eval-restaurant-" + restaurantId + "@tomato.local",
                  null,
                  restaurantRole,
                  true,
                  now));
      Restaurant restaurant =
          restaurantRepository.save(
              new Restaurant(
                  restaurantId,
                  user,
                  "Eval Restaurant " + (i + 1),
                  request.near().lat(),
                  request.near().lng(),
                  true,
                  now));
      // Seed a baseline menu item so evaluators can place server-priced orders cleanly.
      menuItemRepository.save(
          new MenuItem(
              UUID.randomUUID(),
              restaurant,
              "Classic Tomato Combo",
              new BigDecimal("250.00"),
              true,
              now));
      String token = jwtService.generateToken(userId, restaurantId, RoleName.RESTAURANT);
      restaurants.add(new ActorToken(restaurantId.toString(), token));
    }

    List<ActorToken> customers = new ArrayList<>();
    for (int i = 0; i < request.customers(); i++) {
      UUID userId = UUID.randomUUID();
      UUID customerId = UUID.randomUUID();
      UserAccount user =
          userAccountRepository.save(
              new UserAccount(
                  userId,
                  "eval-customer-" + customerId + "@tomato.local",
                  null,
                  customerRole,
                  true,
                  now));
      customerRepository.save(new Customer(customerId, user, "Eval Customer " + (i + 1), now));
      String token = jwtService.generateToken(userId, customerId, RoleName.CUSTOMER);
      customers.add(new ActorToken(customerId.toString(), token));
    }

    return new EvalActorsResponse(riders, restaurants, customers);
  }

  private Role role(RoleName name) {
    return roleRepository
        .findByName(name)
        .orElseThrow(() -> new IllegalStateException("Missing seeded role: " + name));
  }
}
