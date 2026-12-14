package com.friney.fairsplit.network.model.expense.member

import com.friney.fairsplit.network.model.user.User
import java.io.Serializable

data class ExpenseMember(
    val id: Long,
    val user: User
) : Serializable