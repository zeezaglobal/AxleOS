package com.zeezaglobal.axleos.branches

import com.zeezaglobal.axleos.api.BranchDto
import com.zeezaglobal.axleos.api.CreateBranchRequest
import com.zeezaglobal.axleos.api.UpdateBranchRequest
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.UserPrincipal
import com.zeezaglobal.axleos.auth.require
import com.zeezaglobal.axleos.auth.requireBranchAccess
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.plugins.Validation

class BranchService(
    private val db: AppDatabase,
    private val branches: BranchRepository,
) {
    /** Super admins see every branch; everyone else sees the branches they belong to. */
    suspend fun list(actor: UserPrincipal): List<BranchDto> {
        actor.require(Permission.BRANCH_READ)
        return db.query { if (actor.role.isGlobal) branches.listAll() else branches.listByIds(actor.branchIds) }
    }

    suspend fun get(actor: UserPrincipal, id: String): BranchDto {
        actor.require(Permission.BRANCH_READ)
        actor.requireBranchAccess(id)
        return db.query { branches.findById(id) } ?: throw NotFound("Branch not found")
    }

    suspend fun create(actor: UserPrincipal, request: CreateBranchRequest): BranchDto {
        actor.require(Permission.BRANCH_CREATE)
        validate(request.name, request.address)
        return db.query { branches.create(request.name, request.address) }
    }

    /** Super admins, or owners of this branch. */
    suspend fun update(actor: UserPrincipal, id: String, request: UpdateBranchRequest): BranchDto {
        actor.require(Permission.BRANCH_UPDATE)
        actor.requireBranchAccess(id)
        return db.query {
            val branch = branches.findById(id) ?: throw NotFound("Branch not found")
            val name = request.name ?: branch.name
            val address = request.address ?: branch.address
            validate(name, address)
            branches.update(id, name, address)
            branches.findById(id)!!
        }
    }

    private fun validate(name: String, address: String) = Validation.branch(name, address)
}
