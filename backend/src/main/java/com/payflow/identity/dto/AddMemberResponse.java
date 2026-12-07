package com.payflow.identity.dto;

/** temporaryPassword is set only when a new account was created; share it with the person securely. */
public record AddMemberResponse(TeamMemberResponse member, String temporaryPassword) {
}
