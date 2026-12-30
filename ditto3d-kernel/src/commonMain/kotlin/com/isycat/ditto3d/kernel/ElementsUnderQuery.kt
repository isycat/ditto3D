package com.isycat.ditto3d.kernel

/** A place of a view that is [aspect] times as wide as high, in NDC. [reach] is how far from it still counts, as measured up and down. */
class ViewPlace(val ndcX: Float, val ndcY: Float, val reach: Float, val aspect: Float)

/** Asks for all vertices, edges or faces at a place, at most [most]: what shows there first, then what the mesh covers, front to back. */
class ElementsUnderQuery(val viewProjColMajor: FloatArray, val domain: SelectionDomain, val place: ViewPlace, val most: Int)
