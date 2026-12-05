import test from 'node:test'
import assert from 'node:assert/strict'
import { CAMPUS_PLACES, ROAD_EDGES, ROAD_NODES } from '../src/data/campusMapData.js'
import { detectMapIntent, findShortestPath } from '../src/utils/campusMapRouter.js'

test('every POI nodeId exists in ROAD_NODES, is unique, and all ROAD_EDGES endpoints exist', () => {
  const seenNodes = new Set()
  for (const place of CAMPUS_PLACES) {
    assert.ok(ROAD_NODES[place.nodeId], `Missing ROAD_NODE "${place.nodeId}" for place "${place.id}"`)
    assert.ok(!seenNodes.has(place.nodeId), `Duplicate ROAD_NODE "${place.nodeId}" on place "${place.id}"`)
    seenNodes.add(place.nodeId)
  }
  for (const edge of ROAD_EDGES) {
    assert.ok(ROAD_NODES[edge.from], `Missing edge.from "${edge.from}"`)
    assert.ok(ROAD_NODES[edge.to], `Missing edge.to "${edge.to}"`)
  }
})

test('shortest path routes between key campus locations succeed with valid distances', () => {
  const pairs = [
    ['east_gate', 'library'],
    ['heqing_dorm', 'library'],
    ['student_community', 'gymnasium'],
    ['hepai_dorm', 'medical_college'],
    ['dorm_24', 'hejin_canteen'],
    ['dorm_24', 'cainiao_west'],
    ['hecheng_dorm', 'cainiao_north']
  ]
  for (const [from, to] of pairs) {
    const res = findShortestPath(from, to)
    assert.ok(res, `Expected route from ${from} to ${to}`)
    assert.ok(res.points.length >= 2, `Route ${from}->${to} should have >=2 points`)
    assert.ok(res.distanceMeters > 0 && res.distanceMeters < 1500, `Unexpected distance ${res.distanceMeters}m`)
    assert.ok(res.walkMinutes >= 1, 'Expected walkMinutes >= 1')
    assert.ok(res.summaryText.includes('到达'), 'Expected readable Chinese summary')
  }
})

test('detectMapIntent distinguishes wayfinding, place mention, and non-location questions', () => {
  const r1 = detectMapIntent('怎么去图书馆？')
  assert.deepEqual(r1, {
    mode: 'route',
    originId: 'east_gate',
    targetId: 'library',
    originExplicit: false
  })

  const r2 = detectMapIntent('从东门到体育馆怎么走')
  assert.deepEqual(r2, {
    mode: 'route',
    originId: 'east_gate',
    targetId: 'gymnasium',
    originExplicit: true
  })

  const r3 = detectMapIntent('19栋大学生活动中心在哪')
  assert.equal(r3?.mode, 'route')
  assert.equal(r3?.targetId, 'activity_center')

  const r4 = detectMapIntent('图书馆阅览区周末开放到几点？')
  assert.equal(r4?.mode, 'mention')
  assert.equal(r4?.targetId, 'library')

  const r5 = detectMapIntent('缓考申请需要准备哪些材料？')
  assert.equal(r5, null)

  const r6 = detectMapIntent('和润楼怎么去')
  assert.equal(r6?.mode, 'route')
  assert.equal(r6?.targetId, 'library')

  const r7 = detectMapIntent('人文艺术学院在哪')
  assert.equal(r7?.mode, 'route')
  assert.equal(r7?.targetId, 'office_7')

  const r8 = detectMapIntent('从和清苑到和泺楼体育馆')
  assert.equal(r8?.originId, 'heqing_dorm')
  assert.equal(r8?.targetId, 'gymnasium')

  const r9 = detectMapIntent('后勤楼在哪')
  assert.equal(r9?.mode, 'route')
  assert.equal(r9?.targetId, 'logistics_22')

  const r10 = detectMapIntent('菜鸟驿站在哪')
  assert.equal(r10?.mode, 'route')
  assert.equal(r10?.targetId, 'cainiao_west')

  const r11 = detectMapIntent('商业街菜鸟驿站怎么去')
  assert.equal(r11?.mode, 'route')
  assert.equal(r11?.targetId, 'cainiao_north')
})

test('cainiao_west does not cut through unbuilt west field to reach dorm_24, and east_gate->dorm_24 uses south ring road', () => {
  const toDorm24 = findShortestPath('cainiao_west', 'dorm_24')
  assert.ok(toDorm24)
  assert.equal(toDorm24.nodeIds[0], 'n_cainiao_west')
  assert.equal(toDorm24.nodeIds[1], 'n_west_ave_cainiao')
  assert.ok(!toDorm24.nodeIds.includes('n_west_path'), 'Should not cut across unbuilt west field')

  const gateTo24 = findShortestPath('east_gate', 'dorm_24')
  assert.ok(gateTo24)
  assert.ok(
    gateTo24.nodeIds.includes('n_dorm24_path_w') || gateTo24.nodeIds.includes('n_south_7'),
    'Should reach 24栋 via 24栋东西小路 or 7栋南侧南环路'
  )
  assert.ok(gateTo24.nodeIds.includes('n_field_sw'), 'Should reach 24栋 via 西南外环节点')

  const gateToLib = findShortestPath('east_gate', 'library')
  assert.ok(gateToLib)
  assert.ok(gateToLib.nodeIds.includes('n_plaza_s'), 'Should enter 1栋图书馆 via south front plaza')
  assert.ok(!gateToLib.nodeIds.includes('n_lib_north'), 'Should not go behind library on north back road')
})
