//go:build !darwin

package media

func MoveNew(from, to string) (taken bool, err error) { return moveIfFree(from, to) }
