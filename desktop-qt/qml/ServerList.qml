import QtQuick

Item {
    id: list

    property ServerGrid grid
    property real bottomPad: 104
    signal picked(string remarks)
    signal menu(string remarks, Item at, real x, real y)

    function enter(dir) {
        grid.enter(dir)
    }
    function toTop() {
        scrolling.stop()
        flick.contentY = 0
    }
    function reveal(key) {
        const to = grid.revealY(key, flick.contentHeight - flick.height)
        if (to >= 0) {
            scrolling.to = to
            scrolling.restart()
        }
    }

    Binding { target: list.grid; property: "viewWidth"; value: flick.width }
    Binding { target: list.grid; property: "viewHeight"; value: flick.height }
    Binding { target: list.grid; property: "contentY"; value: flick.contentY }

    Flickable {
        id: flick
        anchors.fill: parent
        anchors.topMargin: -list.grid.inset
        anchors.leftMargin: -list.grid.inset
        anchors.rightMargin: -list.grid.inset
        contentWidth: width
        contentHeight: list.grid.contentHeight + list.bottomPad
        boundsBehavior: Flickable.StopAtBounds
        clip: true

        NumberAnimation {
            id: scrolling
            target: flick
            property: "contentY"
            duration: 260
            easing.type: Easing.BezierSpline
            easing.bezierCurve: M.decelerate
        }

        Repeater {
            model: list.grid.visibleItems

            GridCell {
                id: cell
                required kind
                required key
                required property string title
                required property string note
                required property int count
                required current
                required property var model

                grid: list.grid
                ready: body.status === Loader.Ready

                Loader {
                    id: body
                    anchors.fill: parent
                    active: cell.live
                    sourceComponent: cell.kind === "tile" ? tile : cell.kind === "header" ? header : notice
                }
                Component {
                    id: tile
                    Tile {
                        id: t
                        info: cell.model
                        onActiveFocusChanged: if (activeFocus) list.reveal(cell.key)
                        onPicked: list.picked(cell.model.remarks)
                        onMenu: (x, y) => list.menu(cell.model.remarks, t, x, y)
                    }
                }
                Component {
                    id: header
                    Item {
                        Row {
                            x: 2
                            y: 12
                            width: parent.width - 2
                            spacing: 10
                            Rectangle {
                                width: 3
                                height: 22
                                radius: 2
                                color: Theme.primary
                                anchors.verticalCenter: parent.verticalCenter
                            }
                            Column {
                                width: parent.width - 13
                                spacing: 2
                                Row {
                                    spacing: 8
                                    T {
                                        text: cell.title
                                        type: "titleSmall"
                                        color: Theme.primary
                                    }
                                    Rectangle {
                                        anchors.verticalCenter: parent.verticalCenter
                                        width: countLabel.implicitWidth + 12
                                        height: 20
                                        radius: 10
                                        color: Theme.surfaceContainerHigh
                                        T {
                                            id: countLabel
                                            anchors.centerIn: parent
                                            text: String(cell.count)
                                            type: "labelSmall"
                                            color: Theme.onSurfaceVariant
                                            font.features: { "tnum": 1 }
                                        }
                                    }
                                }
                                T {
                                    visible: cell.note !== ""
                                    width: parent.width
                                    text: cell.note
                                    type: "bodySmall"
                                    color: Theme.onSurfaceVariant
                                }
                            }
                        }
                    }
                }
                Component {
                    id: notice
                    Item {
                        Notice {
                            width: parent.width
                            text: cell.model.text
                            onImplicitHeightChanged: list.grid.setNoticeHeight(cell.key, implicitHeight)
                            Component.onCompleted: list.grid.setNoticeHeight(cell.key, implicitHeight)
                        }
                    }
                }
            }
        }
    }
    Bar {
        flick: flick
        anchors.right: flick.right
        anchors.top: flick.top
        anchors.bottom: flick.bottom
    }
}
