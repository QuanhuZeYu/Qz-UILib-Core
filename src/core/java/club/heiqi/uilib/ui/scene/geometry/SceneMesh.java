package club.heiqi.uilib.ui.scene.geometry;

import java.util.Arrays;

/** 已准备的平面三角形纯值，绘制与精确覆盖判断共同消费。 */
public final class SceneMesh {
    public static final SceneMesh EMPTY=new SceneMesh(new double[0]);
    private final double[] positions;
    private final boolean axisRectangle;
    public final double minX,minY,maxX,maxY;
    SceneMesh(double[] positions){this(positions,false);}
    private SceneMesh(double[] positions,boolean rectangle){
        java.util.Objects.requireNonNull(positions, "三角形坐标");
        if (positions.length % 6 != 0) throw new IllegalArgumentException("三角形坐标数量须为6的倍数");
        for(double value:positions)if(!Double.isFinite(value))throw new IllegalArgumentException("网格坐标必须有限");
        this.positions=positions.clone();double left=Double.POSITIVE_INFINITY,top=left,right=Double.NEGATIVE_INFINITY,bottom=right;
        for(int i=0;i<positions.length;i+=2){left=Math.min(left,positions[i]);top=Math.min(top,positions[i+1]);right=Math.max(right,positions[i]);bottom=Math.max(bottom,positions[i+1]);}
        minX=positions.length==0?0:left;minY=positions.length==0?0:top;maxX=positions.length==0?0:right;maxY=positions.length==0?0:bottom;
        axisRectangle=rectangle&&minX<maxX&&minY<maxY;
    }

    /** 每六个坐标依次为三个顶点的 x/y；保留三角形及顶点顺序，输入随后更改不影响网格。 */
    public static SceneMesh triangles(double[] positions) {
        return new SceneMesh(positions);
    }

    public static SceneMesh rectangle(double x,double y,double width,double height){
        if(width<=0||height<=0)return EMPTY;
        return rectangleBounds(x,y,x+width,y+height);
    }
    private static SceneMesh rectangleBounds(double left,double top,double right,double bottom){
        // 与通用三角化共用精确零叉积语义；正边长的乘积也可能下溢为零。
        if((right-left)*(bottom-top)==0)return EMPTY;
        return new SceneMesh(new double[]{left,top,right,top,right,bottom,left,top,right,bottom,left,bottom},true);
    }
    public SceneMesh union(SceneMesh other){
        if(this==other||other.empty())return this;if(empty())return other;
        java.util.List<ScenePath.Contour> contours=new java.util.ArrayList<>();addContours(contours,positions);addContours(contours,other.positions);
        return ScenePathTessellator.fill(contours,ScenePath.FillRule.NON_ZERO);
    }
    private static void addContours(java.util.List<ScenePath.Contour> contours,double[] data){
        for(int i=0;i<data.length;i+=6){double[] triangle=Arrays.copyOfRange(data,i,i+6);
            if(cross(triangle[2]-triangle[0],triangle[3]-triangle[1],triangle[4]-triangle[0],triangle[5]-triangle[1])<0){
                double x=triangle[2],y=triangle[3];triangle[2]=triangle[4];triangle[3]=triangle[5];triangle[4]=x;triangle[5]=y;}
            contours.add(new ScenePath.Contour(triangle,true,true));
        }
    }
    public SceneMesh intersection(SceneMesh other){
        if(empty()||other.empty()||maxX<=other.minX||other.maxX<=minX||maxY<=other.minY||other.maxY<=minY)return EMPTY;
        // 轴对齐交集直接保留精确小数边界，减少嵌套裁剪产生的三角形碎片。
        if(axisRectangle&&other.axisRectangle)return rectangleBounds(Math.max(minX,other.minX),Math.max(minY,other.minY),Math.min(maxX,other.maxX),Math.min(maxY,other.maxY));
        ScenePathTessellator.Triangles output=new ScenePathTessellator.Triangles();
        for(int i=0;i<positions.length;i+=6){double[] triangle=Arrays.copyOfRange(positions,i,i+6);
            other.clipPolygon(triangle,2,polygon->{for(int p=4;p<polygon.length;p+=2)output.add(polygon[0],polygon[1],polygon[p-2],polygon[p-1],polygon[p],polygon[p+1]);});}
        return output.mesh();
    }
    public boolean intersects(SceneMesh other){return !intersection(other).empty();}
    /** 裁剪凸多边形并线性插值顶点属性，输出数组交由消费者持有。 */
    public void clipPolygon(double[] polygon,int stride,java.util.function.Consumer<double[]> output){
        if(stride<2||polygon.length%stride!=0)throw new IllegalArgumentException("多边形顶点格式无效");
        if (empty() || polygon.length / stride < 3) return;
        double left = polygon[0], right = left;
        double top = polygon[1], bottom = top;
        for (int i = stride; i < polygon.length; i += stride) {
            left = Math.min(left, polygon[i]);
            right = Math.max(right, polygon[i]);
            top = Math.min(top, polygon[i + 1]);
            bottom = Math.max(bottom, polygon[i + 1]);
        }
        if (right < minX || left > maxX || bottom < minY || top > maxY) return;
        if (axisRectangle) {
            double[] part = polygon;
            if (left < minX) part = clipAxis(part, stride, 0, minX, true);
            if (right > maxX && part.length >= stride * 3) part = clipAxis(part, stride, 0, maxX, false);
            if (top < minY && part.length >= stride * 3) part = clipAxis(part, stride, 1, minY, true);
            if (bottom > maxY && part.length >= stride * 3) part = clipAxis(part, stride, 1, maxY, false);
            if (part.length >= stride * 3) output.accept(part == polygon ? polygon.clone() : part);
            return;
        }
        // 扫描线分带的圆角和路径，多数三角形与当前图元纵向分离。边界接触仍走精确裁剪。
        for (int i = 0; i < positions.length; i += 6) {
            double ay = positions[i + 1], by = positions[i + 3], cy = positions[i + 5];
            if (ay < top && by < top && cy < top || ay > bottom && by > bottom && cy > bottom) continue;
            double ax = positions[i], bx = positions[i + 2], cx = positions[i + 4];
            if (ax < left && bx < left && cx < left || ax > right && bx > right && cx > right) continue;
            double area = cross(bx - ax, by - ay, cx - ax, cy - ay);
            if (area == 0) continue;
            double direction = Math.copySign(1, area);
            double[] part = clipEdge(polygon, stride, ax, ay, bx, by, direction);
            if (part.length >= stride * 3) part = clipEdge(part, stride, bx, by, cx, cy, direction);
            if (part.length >= stride * 3) part = clipEdge(part, stride, cx, cy, ax, ay, direction);
            if (part.length >= stride * 3) output.accept(part == polygon ? polygon.clone() : part);
        }
    }
    private static double[] clipAxis(double[] points,int stride,int axis,double boundary,boolean minimum){
        double[] output=new double[points.length*2];int size=0,previous=points.length-stride;
        double before=minimum?points[previous+axis]-boundary:boundary-points[previous+axis];
        for(int current=0;current<points.length;current+=stride){
            double after=minimum?points[current+axis]-boundary:boundary-points[current+axis];
            if((before>=0)!=(after>=0)){
                double ratio=before/(before-after);
                for(int v=0;v<stride;v++)output[size++]=v==axis?boundary:points[previous+v]+(points[current+v]-points[previous+v])*ratio;
            }
            if(after>=0){System.arraycopy(points,current,output,size,stride);size+=stride;}
            previous=current;before=after;
        }
        return Arrays.copyOf(output,size);
    }
    private static double[] clipEdge(double[] points, int stride, double ax, double ay,
            double bx, double by, double direction) {
        // 仅发生跨边时才需要新顶点。整段在同侧时，沿用输入或空结果。
        double[] output = null;
        int size = 0, previous = points.length - stride;
        double before = cross(bx - ax, by - ay, points[previous] - ax, points[previous + 1] - ay) * direction;
        for (int current = 0; current < points.length; current += stride) {
            double after = cross(bx - ax, by - ay, points[current] - ax, points[current + 1] - ay) * direction;
            if ((before >= 0) != (after >= 0)) {
                if (output == null) {
                    // 每条输入边至多产生一个交点和当前端点。
                    output = new double[points.length * 2];
                    if (before >= 0) {
                        size = current;
                        System.arraycopy(points, 0, output, 0, size);
                    }
                }
                double ratio = before / (before - after);
                for (int v = 0; v < stride; v++) {
                    double start = points[previous + v];
                    output[size++] = start + (points[current + v] - start) * ratio;
                }
            }
            if (output != null && after >= 0) {
                System.arraycopy(points, current, output, size, stride);
                size += stride;
            }
            previous = current;
            before = after;
        }
        if (output == null) return before >= 0 ? points : EMPTY.positions;
        return Arrays.copyOf(output, size);
    }
    public int vertexCount(){return positions.length/2;}
    public int triangleCount(){return positions.length/6;}
    public double x(int vertex){return positions[vertex*2];}
    public double y(int vertex){return positions[vertex*2+1];}
    public boolean empty(){return positions.length==0;}
    public SceneMesh transformed(SceneTransform transform){
        if(transform.identity()||empty())return this;double[] result=new double[positions.length];
        for(int i=0;i<positions.length;i+=2){result[i]=transform.x(positions[i],positions[i+1]);result[i+1]=transform.y(positions[i],positions[i+1]);}
        // 仅严格轴向矩阵延续矩形事实；旋转的浮点余弦和一般斜切仍走原网格。
        boolean axis=axisRectangle&&(transform.b==0&&transform.c==0||transform.a==0&&transform.d==0);
        return new SceneMesh(result,axis);
    }
    public boolean contains(double x,double y){
        if(empty()||x<minX||x>maxX||y<minY||y>maxY)return false;
        for(int i=0;i<positions.length;i+=6){
            double a=cross(positions[i+2]-positions[i],positions[i+3]-positions[i+1],x-positions[i],y-positions[i+1]);
            double b=cross(positions[i+4]-positions[i+2],positions[i+5]-positions[i+3],x-positions[i+2],y-positions[i+3]);
            double c=cross(positions[i]-positions[i+4],positions[i+1]-positions[i+5],x-positions[i+4],y-positions[i+5]);
            if((a>=0&&b>=0&&c>=0||a<=0&&b<=0&&c<=0)&&cross(positions[i+2]-positions[i],positions[i+3]-positions[i+1],positions[i+4]-positions[i],positions[i+5]-positions[i+1])!=0)return true;
        }
        return false;
    }
    public double area(){double area=0;for(int i=0;i<positions.length;i+=6)
        area+=Math.abs(cross(positions[i+2]-positions[i],positions[i+3]-positions[i+1],positions[i+4]-positions[i],positions[i+5]-positions[i+1]))*0.5;return area;}
    static double cross(double x,double y,double u,double v){return x*v-y*u;}
    @Override public boolean equals(Object other){return other instanceof SceneMesh&&Arrays.equals(positions,((SceneMesh)other).positions);}
    @Override public int hashCode(){return Arrays.hashCode(positions);}
}
