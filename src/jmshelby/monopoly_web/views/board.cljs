(ns jmshelby.monopoly-web.views.board
  "The board, drawn as a 700 by 700 picture. Squares are numbered from Go,
  as 0, and go clockwise from the bottom right corner."
  (:require
   [clojure.string :as str]
   [reagent.core :as r]
   [reagent.dom :as rdom]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly-web.labels :as labels]
   [jmshelby.monopoly-web.views.parts :as parts]))

;; ======= Colors ==============================

(def ^:private group-colors
  {:brown      "#8a5a3c"
   :light-blue "#9bdcf5"
   :purple     "#d455a0"
   :orange     "#f09a2e"
   :red        "#e2382f"
   :yellow     "#f6dd3c"
   :green      "#2a9a57"
   :blue       "#2d62c9"
   :railroad   "#26332d"
   :utility    "#8fa39a"})

(def ^:private paper "#cfe8d5")
(def ^:private ink "#17342a")

(def ^:private heat-steps
  [[207 232 213] [247 224 138] [245 165 74] [226 83 61] [150 28 72]])

(defn- heat-color
  "The color for a share of the most landings, from 0 to 1. The square root
  keeps a very popular square from making all the others look alike."
  [share]
  (let [place     (* (js/Math.sqrt share) (dec (count heat-steps)))
        step      (min (int place) (- (count heat-steps) 2))
        [from to] (subvec heat-steps step (+ step 2))
        mix       (fn [a b] (js/Math.round (+ a (* (- place step) (- b a)))))]
    (str "rgb(" (str/join "," (map mix from to)) ")")))

(defn- heat-text-color [share]
  (if (< share 0.66) "#000" "#fff"))

;; ======= Places ==============================

;; Everything on a square is placed as if the square were in the bottom row,
;; then turned to its side of the board, a quarter turn at a time.

(defn- turn-point [[x y] quarters]
  (nth (iterate (fn [[x y]] [(- 700 y) x]) [x y]) quarters))

(defn- turn-box [[x y w h] quarters]
  (let [[ax ay] (turn-point [x y] quarters)
        [bx by] (turn-point [(+ x w) (+ y h)] quarters)]
    [(min ax bx) (min ay by) (abs (- bx ax)) (abs (- by ay))]))

(defn- left-edge
  "Where a square starts in the bottom row. The corner is 80 wide, the rest 60."
  [square]
  (- 620 (* 60 (mod square 10))))

(defn- width [square]
  (if (zero? (mod square 10)) 80 60))

(defn- quarters [square]
  (quot square 10))

(defn square-box
  "[x y width height] of a square."
  [square]
  (turn-box [(left-edge square) 620 (width square) 80] (quarters square)))

(defn square-at
  "The square at a point of the picture, or nil in the middle of the board."
  [px py]
  (first (filter (fn [square]
                   (let [[x y w h] (square-box square)]
                     (and (<= x px (+ x w)) (<= y py (+ y h)))))
                 (range 40))))

(defn- spot
  "The point this far in from a square's inner edge, and this far beside its
  middle. A corner has no inner edge, so there it's from the top."
  [square depth beside]
  (if (zero? (mod square 10))
    (let [[x y] (square-box square)]
      [(+ x 40 beside) (+ y depth)])
    (turn-point [(+ (left-edge square) 30 beside) (+ 620 depth)] (quarters square))))

(defn- token-spot
  "[x y radius] for the token of the player in this seat. Each has their own
  spot around this depth, so they don't cover each other. On the heat map they
  line up along the outer edge instead, to leave the count readable."
  [square depth seat total heat?]
  (let [columns           (if (< 4 total) 3 2)
        spread            (fn [i n gap] (* gap (- i (/ (dec n) 2))))
        [depth beside r]  (if heat?
                            [70 (spread seat total (min 14 (/ 41 (dec total)))) 8]
                            [(+ depth (spread (quot seat columns) 2 22))
                             (spread (rem seat columns) columns (if (< 4 total) 19.5 22))
                             (if (< 4 total) 8.5 10)])
        [cx cy]           (spot square depth beside)]
    [cx cy r]))

;; ======= Squares =============================

(def ^:private jail 10)

(def ^:private squares
  "What's always on each square. Words are at the inner edge, and tokens beside
  them. Nobody's token stays on Go to Jail, so its words can be in the middle."
  (let [group (into {}
                    (map (juxt :name #(or (:group-name %) (:type %))))
                    (:properties defs/board))]
    (vec (map-indexed
          (fn [square {:keys [type name]}]
            (merge {:label (labels/square-label square)}
                   (case type
                     :property   {:property name :color (group-colors (group name)) :token-depth 40}
                     :go         {:lines ["GO"] :size 24 :depth 18 :token-depth 56}
                     :jail       {:lines ["JAIL"] :size 22 :depth 18 :token-depth 56}
                     :free       {:lines ["FREE"] :size 22 :depth 18 :token-depth 56}
                     :go-to-jail {:lines ["TO" "JAIL"] :size 22 :depth 40 :token-depth 40}
                     :card       {:lines ["?"] :size 28 :depth 20 :token-depth 56}
                     :tax        {:lines ["TAX"] :size 17 :depth 18 :token-depth 56})))
          (:cells defs/board)))))

(defn- facts
  "What a square shows, in words."
  [{:keys [player houses mortgaged] :or {houses 0}} players landings]
  (cond-> []
    player         (conj (str "owned by " (:name (nth players player))))
    mortgaged      (conj "mortgaged")
    (= 5 houses)   (conj "hotel")
    (< 0 houses 5) (conj (labels/counted houses "house"))
    landings       (conj (labels/counted landings "landing"))))

(defn about
  "A square's name, and what the board shows of it in words. The options are
  those of the board."
  [number {:keys [frame players heat]}]
  (let [{:keys [label property]} (squares number)
        owned                    (get (:owners frame) property)]
    {:label label
     :facts (vec (concat (when (and property (not owned))
                           ["nobody owns it"])
                         (when (= jail number)
                           (for [seat (sort (:jail frame))]
                             (str (:name (nth players seat)) " is in jail")))
                         (facts owned players (when heat (nth heat number)))))}))

(defn- rect [[x y w h] attributes]
  [:rect (merge {:x x :y y :width w :height h} attributes)])

(defn- text
  "Lines of text around a point."
  [[x y] size attributes lines]
  (into [:<>]
        (map-indexed (fn [i line]
                       [:text (merge {:x           x
                                      :y           (+ y (* size (- i (/ (dec (count lines)) 2))))
                                      :dy          "0.36em"
                                      :font-size   size
                                      :font-weight 600
                                      :text-anchor "middle"
                                      :fill        ink}
                                     attributes)
                        line])
                     lines)))

(defn- buildings [x houses place]
  (if (= 5 houses)
    [rect (place [(+ x 4) 623 26 10]) {:class "hotel" :fill "#b3120f" :stroke "#fff"}]
    (into [:<>]
          (for [i (range houses)]
            [rect (place [(+ x 4 (* 13 i)) 623 10 10]) {:class "house" :fill "#0b5c2c" :stroke "#fff"}]))))

(defn- square
  "One square. landings is nil when the heat map is off."
  [number {:keys [player houses mortgaged] :as owned} players landings most]
  (let [{:keys [label property color lines size depth]} (squares number)
        x     (left-edge number)
        w     (width number)
        place #(turn-box % (quarters number))
        share (when landings (/ landings most))]
    [:g
     [:title (str/join ", " (cons label (facts owned players landings)))]
     [rect (place [x 620 w 80])
      {:class "square" :fill (if share (heat-color share) paper) :stroke "#4d6b5c"}]
     (when property
       [rect (place [x 620 w 16]) {:class "group" :fill color}])
     ;; Not over the group's color, which would look like another one
     (when (and mortgaged (not landings))
       [rect (place [x 636 w 64]) {:class "mortgaged" :fill "#0c1a15" :fill-opacity 0.45}])
     (cond
       landings
       [text (spot number 40 0) 24 {:class "count" :fill (heat-text-color share)} [(str landings)]]

       owned
       [:<>
        [rect (place [(+ x 4) 686 (- w 8) 10]) {:class "outline" :rx 3 :fill "#10231b"}]
        [rect (place [(+ x 5.5) 687.5 (- w 11) 7])
         {:class "owner" :rx 2 :fill (parts/seat-color (:color (nth players player)))}]
        [buildings x houses place]]

       lines
       [text (spot number depth 0) size nil lines])]))

;; ======= Tokens ==============================

(defn- token-place
  "token-spot, at the depth where tokens go on this square."
  [square seat total heat?]
  (token-spot square (:token-depth (squares square)) seat total heat?))

(defn walk-keyframes
  "The animation of a token that goes over the squares of a route, at an even
  speed. It's drawn on the last square, so its places are relative to that.
  Nil if it doesn't go anywhere."
  [route seat total heat?]
  (let [points      (for [square route] (vec (take 2 (token-place square seat total heat?))))
        [to-x to-y] (last points)
        distances   (reductions + 0 (map (fn [[ax ay] [bx by]] (js/Math.hypot (- bx ax) (- by ay)))
                                         points (rest points)))
        length      (last distances)]
    (when (pos? length)
      (for [[[x y] distance] (map vector points distances)]
        {:transform (str "translate(" (- x to-x) "px, " (- y to-y) "px)")
         :offset    (/ distance length)}))))

;; In milliseconds. Less than a turn takes at normal speed.
(def ^:private walk-time 300)

(defn- walk! [element keyframes]
  ;; The style for less motion doesn't reach animations that are started here
  (when-not (.-matches (js/matchMedia "(prefers-reduced-motion: reduce)"))
    (.animate element (clj->js keyframes) #js {:duration walk-time})))

(defn- token
  "A player's token. When the next turn comes with a route, it walks there."
  [_]
  (let [walking (atom nil)]
    (r/create-class
     {:display-name "token"
      :component-did-update
      (fn [this [_ before]]
        (let [{:keys [turn route seat total heat?]} (r/props this)]
          (when (not= turn (:turn before))
            (some-> ^js @walking .cancel)
            (reset! walking (when-let [keyframes (and (= turn (some-> (:turn before) inc))
                                                      (walk-keyframes route seat total heat?))]
                              (walk! (rdom/dom-node this) keyframes))))))
      :reagent-render
      (fn [{:keys [cell seat total heat? player jailed?]}]
        (let [{:keys [name color]} player
              [x y r]              (token-place cell seat total heat?)]
          [:g
           [:circle {:cx x :cy y :r r :fill (parts/seat-color color) :stroke "#0c1a15" :stroke-width 3}
            [:title name]]
           ;; Bars
           (when jailed?
             [:path {:d (str "M" (- x 4) " " (- y r) "v" (* 2 r) "M" (+ x 4) " " (- y r) "v" (* 2 r))
                     :stroke "#0c1a15" :stroke-width 3}])]))})))

;; ======= The board ===========================

(defn- heat-key [most]
  [:<>
   (into [:<>]
         (for [i (range 20)]
           [rect [(+ 210 (* 14 i)) 520 14.5 16] {:fill (heat-color (/ i 19))}]))
   [text [210 558] 24 {:text-anchor "start"} ["0"]]
   [text [490 558] 24 {:text-anchor "end"} [(labels/counted most "landing")]]])

(defn- summary
  "What the board shows, for those who can't see it."
  [{:keys [frame players heat turn turns]}]
  (let [{:keys [owners out]} frame
        owned                (frequencies (map :player (vals owners)))
        most                 (when heat (apply max heat))]
    (str "Game board"
         (when turn (str ", turn " turn))
         (when turns (str " of " turns))
         (when frame
           (str ". "
                (labels/join-names
                 (for [[seat {:keys [name]}] (map-indexed vector players)]
                   (if (contains? out seat)
                     (str name " is bankrupt")
                     (str name " owns " (labels/counted (get owned seat 0) "property" "properties")))))
                "."))
         (when (and most (pos? most))
           (str " Most landings: " (labels/square-label (.indexOf heat most)) ", with " (labels/number most) ".")))))

(defn board
  "The board after a turn. frame is a frame of a recording with :owners as the
  map of who owns what, or nil for an empty board. heat is how often each
  square was landed on, to color the squares by it, or nil. With turn, screen
  readers say which turn it is, and with turns, of how many. route is every
  square that the player whose turn it was went over, if they should be seen
  walking there from the turn before."
  [{:keys [frame players heat turn route] :as options}]
  (let [most (when heat (max 1 (apply max heat)))]
    [:svg.board {:viewBox "0 0 700 700" :role "img" :aria-label (summary options)}
     ;; The titles are for a mouse resting on a square, not to be read out one by one
     [:g {:aria-hidden true}
      [:rect {:width 700 :height 700 :fill "#b5d6be"}]
      (into [:<>]
            (for [number (range 40)]
              [square number (get (:owners frame) (:property (squares number))) players
               (when heat (nth heat number)) most]))
      (when heat [heat-key most])
      (when frame
        (into [:<>]
              (for [[seat player] (map-indexed vector players)
                    :when (not (contains? (:out frame) seat))]
                ^{:key seat}
                [token {:cell    (nth (:cells frame) seat)
                        :seat    seat
                        :total   (count players)
                        :heat?   (some? heat)
                        :player  player
                        :jailed? (contains? (:jail frame) seat)
                        :turn    turn
                        :route   (when (= seat (:player frame)) route)}])))]]))
