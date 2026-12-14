package com.friney.fairsplit.network.model.user

import java.io.Serializable

data class User(
    var id: Long,
    var name: String,
    var displayName: String
) : Serializable