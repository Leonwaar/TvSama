package com.streamflixreborn.streamflix.database.dao

import com.streamflixreborn.streamflix.database.entities.DownloadJob

interface DownloadJobDao {
    fun getAllJobs(): List<DownloadJob>
    fun getJobById(id: String): DownloadJob?
    fun insertJob(job: DownloadJob)
    fun updateJob(job: DownloadJob)
    fun deleteJob(id: String)
    fun countByContentId(contentId: String): Int
}
