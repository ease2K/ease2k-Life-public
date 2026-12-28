type Rider = {
  id: number; online?: boolean; status: number; active?: number; capacity?: number; district?: string
}
type Delivery = { state: string; district: string; riderId?: number }

// 与手动指派条件一致。自动派单才会跳过曾拒单的骑手，手动转派不做该限制。
export function assignmentOptions<T extends Rider>(task: Delivery | undefined, staff: T[]) {
  if (!task || !['WAITING', 'OFFERED', 'ACCEPTED'].includes(task.state)) return []
  return staff.filter(rider => rider.online && rider.status && rider.id !== task.riderId &&
    Number(rider.active) < Number(rider.capacity) && (!rider.district || rider.district === task.district))
}
