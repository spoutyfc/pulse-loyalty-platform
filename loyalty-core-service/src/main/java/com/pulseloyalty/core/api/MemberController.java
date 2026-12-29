package com.pulseloyalty.core.api;

import com.pulseloyalty.core.account.MemberService;
import com.pulseloyalty.core.account.MemberService.MemberView;
import com.pulseloyalty.core.account.Tier;
import com.pulseloyalty.core.balance.BalanceQueryService;
import com.pulseloyalty.core.balance.BalanceView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members")
@Tag(name = "Members")
class MemberController {

  record EnrollMemberRequest(
      @NotBlank @Email @Size(max = 254) String email,
      @NotBlank @Size(max = 100) String firstName,
      @NotBlank @Size(max = 100) String lastName) {}

  record MemberResponse(
      UUID id, String email, String firstName, String lastName, Tier tier, Instant enrolledAt) {

    static MemberResponse of(MemberView view) {
      var member = view.member();
      return new MemberResponse(
          member.getId(),
          member.getEmail(),
          member.getFirstName(),
          member.getLastName(),
          view.account().getTier(),
          member.getEnrolledAt());
    }
  }

  private final MemberService members;
  private final BalanceQueryService balances;

  MemberController(MemberService members, BalanceQueryService balances) {
    this.members = members;
    this.balances = balances;
  }

  @PostMapping
  @Operation(summary = "Enrol a member", description = "Email addresses are unique.")
  ResponseEntity<MemberResponse> enroll(@Valid @RequestBody EnrollMemberRequest request) {
    var created =
        MemberResponse.of(members.enroll(request.email(), request.firstName(), request.lastName()));
    return ResponseEntity.created(URI.create("/api/v1/members/" + created.id())).body(created);
  }

  @GetMapping("/{memberId}")
  @Operation(summary = "Get a member profile")
  MemberResponse get(@PathVariable UUID memberId) {
    return MemberResponse.of(members.get(memberId));
  }

  @GetMapping("/{memberId}/balance")
  @Operation(
      summary = "Get the points balance",
      description = "Served from Spanner, or from Oracle when Spanner cannot answer.")
  BalanceView balance(@PathVariable UUID memberId) {
    return balances.balanceOf(memberId);
  }
}
